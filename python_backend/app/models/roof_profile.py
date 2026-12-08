"""Mathematical roof parameter validation; never infers style or repairs a design."""
import math

MAX_KNOTS = 64
MAX_EXPONENT = 32.0
MAX_CORNER_LIFT = 16.0
MAX_CORNER_LIFT_EXTENT = 0.95
MAX_CORNER_LIFT_EXPONENT = 16.0
MAX_RIDGE_COMPONENT_SPECS = 8
MAX_RIDGE_HEIGHT = 8
MAX_RIDGE_WIDTH = 3
MIN_RIDGE_SPACING = 1.0
MAX_RIDGE_SPACING = 32.0
_RIDGE_ROLES = ("ridge_crest", "hip_ridge", "ridge_terminal", "apex_finial")
_RIDGE_POINT_ROLES = ("ridge_terminal", "apex_finial")
_RIDGE_PLACEMENT_MODES = ("continuous", "array")
_RIDGE_PROFILES = ("rectangular", "stepped", "slab_cap", "wall_crest")
_RIDGE_END_STYLES = ("flat", "upturned", "stepped")
_RIDGE_SPEC_KEYS = frozenset({
    "role", "material", "cap_material", "capMaterial",
    "placement_mode", "placementMode", "spacing", "height", "width",
    "profile", "end_style", "endStyle", "strict_attachment", "strictAttachment",
    "target_edges", "targetEdges", "target_edge_kinds", "targetEdgeKinds",
})
_RIDGE_SPEC_ALIAS_PAIRS = (
    ("cap_material", "capMaterial"),
    ("placement_mode", "placementMode"),
    ("end_style", "endStyle"),
    ("strict_attachment", "strictAttachment"),
    ("target_edges", "targetEdges"),
    ("target_edge_kinds", "targetEdgeKinds"),
)
_WALL_CAPABLE_BASES = frozenset({
    "minecraft:cobblestone", "minecraft:mossy_cobblestone",
    "minecraft:andesite", "minecraft:diorite", "minecraft:granite",
    "minecraft:sandstone", "minecraft:red_sandstone", "minecraft:prismarine",
    "minecraft:blackstone", "minecraft:polished_blackstone",
    "minecraft:cobbled_deepslate", "minecraft:polished_deepslate",
    "minecraft:deepslate_tiles", "minecraft:tuff", "minecraft:polished_tuff",
})
_NON_SLAB_BLOCKS = frozenset({
    "minecraft:gold_block", "minecraft:iron_block", "minecraft:diamond_block",
    "minecraft:emerald_block", "minecraft:netherite_block", "minecraft:lapis_block",
    "minecraft:redstone_block", "minecraft:coal_block", "minecraft:glass",
    "minecraft:obsidian", "minecraft:glowstone", "minecraft:sea_lantern", "minecraft:bedrock",
})
PROFILE_FIELDS = (
    "roof_slope_profile", "roof_profile_exponent", "roof_profile_knots",
    "corner_lift", "corner_lift_extent", "corner_lift_exponent",
    "roof_voxel_resolution", "roof_seam_fill", "roof_ridge_components",
    "roof_topology_components",
)
PROFILE_ALIASES = dict(zip(PROFILE_FIELDS, (
    "roofSlopeProfile", "roofProfileExponent", "roofProfileKnots",
    "cornerLift", "cornerLiftExtent", "cornerLiftExponent",
    "roofVoxelResolution", "roofSeamFill", "roofRidgeComponents",
    "roofTopologyComponents",
)))


def _number(value, path):
    try:
        finite = not isinstance(value, bool) and isinstance(value, (int, float)) and math.isfinite(value)
    except OverflowError:
        finite = False
    if not finite:
        raise ValueError(f"params.{path}: must be a finite JSON number")
    return float(value)


_SLOPE_PROFILE_ALIASES = {
    "linear": "linear", "none": "linear", "japanese": "linear", "日式": "linear", "hui": "linear", "徽": "linear",
    "curved": "curved", "chinese": "curved", "中式": "curved",
    "thai": "thai", "泰式": "thai",
    "gothic": "gothic", "哥特": "gothic",
    "power": "power",
    "piecewise_linear": "piecewise_linear",
}


def _normalize_profile_mode(value):
    if value is None or isinstance(value, bool) or not isinstance(value, str):
        raise ValueError("params.roof_slope_profile: must be a profile mode string")
    v = value.strip().lower()
    if v not in _SLOPE_PROFILE_ALIASES:
        raise ValueError(f"params.roof_slope_profile: unknown slope profile: {v}")
    return _SLOPE_PROFILE_ALIASES[v]


def _canonical_knots(value):
    if not isinstance(value, list) or not 2 <= len(value) <= MAX_KNOTS:
        raise ValueError("params.roof_profile_knots: must contain 2..64 pairs")
    result = []
    for i, pair in enumerate(value):
        path = f"roof_profile_knots[{i}]"
        if not isinstance(pair, list) or len(pair) != 2:
            raise ValueError(f"params.{path}: must be a pair")
        result.append([_number(pair[0], f"{path}[0]"), _number(pair[1], f"{path}[1]")])
    return result


_VOXEL_RESOLUTION_ALIASES = {
    "integer": "integer", "full": "integer",
    "half_block": "half_block", "half": "half_block", "slab": "half_block",
}


def _normalize_voxel_resolution(value):
    if value is None or isinstance(value, bool) or not isinstance(value, str):
        raise ValueError("params.roof_voxel_resolution: must be 'integer' or 'half_block'")
    v = value.strip().lower()
    if v not in _VOXEL_RESOLUTION_ALIASES:
        raise ValueError("params.roof_voxel_resolution: must be 'integer' or 'half_block'")
    return _VOXEL_RESOLUTION_ALIASES[v]


def _normalize_bool(key, value):
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        v = value.strip().lower()
        if v == "true":
            return True
        if v == "false":
            return False
    raise ValueError(f"params.{key}: must be true or false")


def _normalize_field(key, value):
    if key == "roof_slope_profile":
        return _normalize_profile_mode(value)
    if key in ("roof_profile_exponent", "corner_lift", "corner_lift_extent", "corner_lift_exponent"):
        return _number(value, key)
    if key == "roof_profile_knots":
        return _canonical_knots(value)
    if key == "roof_voxel_resolution":
        return _normalize_voxel_resolution(value)
    if key == "roof_seam_fill":
        return _normalize_bool(key, value)
    return value


def _selected(params, key):
    sources = params.get("design_sources") or {}
    if not isinstance(sources, dict):
        sources = {}
    ranks = {"USER_EXPLICIT": 4, "AI_PLANNED": 3, "COMPILER_INFERRED": 1, "DERIVED_GEOMETRY": 1, "TECHNICAL_DEFAULT": 0}
    candidates = [(ranks.get(str(sources.get(k, "")).upper(), 3), k, params[k])
                  for k in (key, PROFILE_ALIASES[key]) if k in params]
    if not candidates:
        return False, None, -1
    rank = max(r for r, _, _ in candidates)
    normalized = [_normalize_field(key, v) for r, _, v in candidates if r == rank]
    if any(v != normalized[0] for v in normalized[1:]):
        raise ValueError(f"params.{key}: conflicting aliases")
    return True, normalized[0], rank


def validate_roof_corner_lift(params):
    if not any(k in params for k in ("corner_lift", "cornerLift", "corner_lift_extent", "cornerLiftExtent",
                                     "corner_lift_exponent", "cornerLiftExponent")):
        return
    has_lift, lift, _ = _selected(params, "corner_lift")
    has_extent, extent, _ = _selected(params, "corner_lift_extent")
    has_exp, exp, _ = _selected(params, "corner_lift_exponent")
    if not has_lift:
        if has_extent:
            raise ValueError("params.corner_lift_extent: requires corner_lift")
        if has_exp:
            raise ValueError("params.corner_lift_exponent: requires corner_lift")
        return
    if not 0.0 <= lift <= MAX_CORNER_LIFT:
        raise ValueError("params.corner_lift: must be in [0, 16]")
    if has_extent and not 0.0 < extent <= MAX_CORNER_LIFT_EXTENT:
        raise ValueError("params.corner_lift_extent: must be in (0, 0.95]")
    if has_exp and not 0.0 < exp <= MAX_CORNER_LIFT_EXPONENT:
        raise ValueError("params.corner_lift_exponent: must be in (0, 16]")


def _ridge_int(value, min_val, max_val, path):
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError(f"params.{path}: must be an integer in [{min_val}, {max_val}]")
    try:
        dv = float(value)
        finite = math.isfinite(dv)
    except OverflowError:
        finite = False
    if not finite or dv != math.floor(dv) or dv < min_val or dv > max_val:
        raise ValueError(f"params.{path}: must be an integer in [{min_val}, {max_val}]")
    return int(dv)


def _ridge_spec_alias(spec, snake, camel, idx):
    has_s = snake in spec and spec[snake] is not None
    has_c = camel in spec and spec[camel] is not None
    if has_s and has_c:
        vs, vc = spec[snake], spec[camel]
        if isinstance(vs, str) and isinstance(vc, str):
            if vs.strip().lower() != vc.strip().lower():
                raise ValueError(f"params.roof_ridge_components[{idx}].{snake}: conflicting aliases")
        elif vs != vc or type(vs) is not type(vc):
            raise ValueError(f"params.roof_ridge_components[{idx}].{snake}: conflicting aliases")
        return vs
    if has_s:
        return spec[snake]
    if has_c:
        return spec[camel]
    return None


def validate_roof_ridge_components(params):
    has_s = "roof_ridge_components" in params
    has_c = "roofRidgeComponents" in params
    if not has_s and not has_c:
        return
    if has_s and has_c:
        if params["roof_ridge_components"] != params["roofRidgeComponents"]:
            raise ValueError("params.roof_ridge_components: conflicting aliases")
        raw = params["roof_ridge_components"]
    else:
        raw = params["roof_ridge_components"] if has_s else params["roofRidgeComponents"]

    if raw is None:
        return
    if isinstance(raw, bool):
        if raw is False:
            return
        raise ValueError("params.roof_ridge_components: must be a list of specs or false/'none'")
    if isinstance(raw, str):
        if raw.strip().lower() in ("", "none", "off", "false"):
            return
        raise ValueError("params.roof_ridge_components: unknown string value (use 'none' to opt out or provide a list)")
    if not isinstance(raw, list):
        raise ValueError("params.roof_ridge_components: must be a JSON array of component specs or 'none'")
    if len(raw) > MAX_RIDGE_COMPONENT_SPECS:
        raise ValueError(f"params.roof_ridge_components: at most {MAX_RIDGE_COMPONENT_SPECS} entries allowed")

    seen_roles = set()
    for i, item in enumerate(raw):
        prefix = f"roof_ridge_components[{i}]"
        if not isinstance(item, dict):
            raise ValueError(f"params.{prefix}: each entry must be a JSON object")
        for k in item.keys():
            if k not in _RIDGE_SPEC_KEYS:
                raise ValueError(f"params.{prefix}.{k}: unknown key")
        for snake, camel in _RIDGE_SPEC_ALIAS_PAIRS:
            _ridge_spec_alias(item, snake, camel, i)

        role_raw = item.get("role")
        if not isinstance(role_raw, str) or role_raw.strip().lower() not in _RIDGE_ROLES:
            raise ValueError(f"params.{prefix}.role: must be one of {_RIDGE_ROLES}")
        role = role_raw.strip().lower()
        if role in seen_roles:
            raise ValueError(f"params.{prefix}.role: duplicate role '{role}'")
        seen_roles.add(role)

        if "material" in item:
            mat_raw = item["material"]
            if not isinstance(mat_raw, str) or not mat_raw.strip():
                raise ValueError(f"params.{prefix}.material: must be a non-empty block id string")
            material = mat_raw.strip()
            if ":" not in material:
                material = f"minecraft:{material}"
        else:
            material = None
        cap_raw = _ridge_spec_alias(item, "cap_material", "capMaterial", i)
        if cap_raw is not None and (not isinstance(cap_raw, str) or not cap_raw.strip()):
            raise ValueError(f"params.{prefix}.cap_material: must be a non-empty block id string")

        mode_raw = _ridge_spec_alias(item, "placement_mode", "placementMode", i)
        if mode_raw is None:
            mode = "continuous"
        elif isinstance(mode_raw, str) and mode_raw.strip().lower() in _RIDGE_PLACEMENT_MODES:
            mode = mode_raw.strip().lower()
        else:
            raise ValueError(f"params.{prefix}.placement_mode: must be 'continuous' or 'array'")
        if mode == "array" and role in _RIDGE_POINT_ROLES:
            raise ValueError(f"params.{prefix}.placement_mode: 'array' is not supported on point role '{role}'")

        if "spacing" in item and item["spacing"] is not None:
            if mode == "continuous":
                raise ValueError(f"params.{prefix}.spacing: requires placement_mode='array'")
            sp = _number(item["spacing"], f"{prefix}.spacing")
            if not MIN_RIDGE_SPACING <= sp <= MAX_RIDGE_SPACING:
                raise ValueError(f"params.{prefix}.spacing: must be in [{MIN_RIDGE_SPACING}, {MAX_RIDGE_SPACING}]")

        height = 1
        if "height" in item and item["height"] is not None:
            height = _ridge_int(item["height"], 1, MAX_RIDGE_HEIGHT, f"{prefix}.height")

        width = 1
        if "width" in item and item["width"] is not None:
            width = _ridge_int(item["width"], 1, MAX_RIDGE_WIDTH, f"{prefix}.width")
            if role == "hip_ridge" and width > 1:
                raise ValueError(f"params.{prefix}.width: hip_ridge supports width=1 only")

        prof_raw = item.get("profile")
        if prof_raw is None:
            profile = "rectangular"
        elif isinstance(prof_raw, str) and prof_raw.strip().lower() in _RIDGE_PROFILES:
            profile = prof_raw.strip().lower()
        else:
            raise ValueError(f"params.{prefix}.profile: must be one of {_RIDGE_PROFILES}")
        if profile == "stepped" and height < 2:
            raise ValueError(f"params.{prefix}.profile: 'stepped' requires height >= 2")

        if material is not None:
            locked = "[" in material
            base_lower = (material.split("[", 1)[0] if locked else material).lower()
            if profile == "wall_crest":
                if locked and not base_lower.endswith("_wall"):
                    raise ValueError(f"params.{prefix}.profile: locked BlockState conflicts with profile='wall_crest'")
                if not base_lower.endswith("_wall") and not base_lower.endswith("_bricks") and base_lower not in _WALL_CAPABLE_BASES:
                    raise ValueError(f"params.{prefix}.profile: material '{material}' has no wall variant for profile='wall_crest'")
            if profile == "slab_cap" and cap_raw is None:
                if locked and not base_lower.endswith("_slab"):
                    raise ValueError(f"params.{prefix}.profile: locked BlockState conflicts with profile='slab_cap'")
                if not base_lower.endswith("_slab") and base_lower in _NON_SLAB_BLOCKS:
                    raise ValueError(f"params.{prefix}.profile: material '{material}' has no slab variant for profile='slab_cap'")

        for list_key in ("target_edges", "target_edge_kinds"):
            camel = "targetEdges" if list_key == "target_edges" else "targetEdgeKinds"
            lv = _ridge_spec_alias(item, list_key, camel, i)
            if lv is not None:
                if not isinstance(lv, list) or any(not isinstance(e, str) or not e.strip() for e in lv):
                    raise ValueError(f"params.{prefix}.{list_key}: must be a list of non-blank strings")

        end_raw = _ridge_spec_alias(item, "end_style", "endStyle", i)
        if end_raw is not None:
            if role != "ridge_terminal":
                raise ValueError(f"params.{prefix}.end_style: only supported on role='ridge_terminal'")
            if not isinstance(end_raw, str) or end_raw.strip().lower() not in _RIDGE_END_STYLES:
                raise ValueError(f"params.{prefix}.end_style: must be one of {_RIDGE_END_STYLES}")

        strict_raw = _ridge_spec_alias(item, "strict_attachment", "strictAttachment", i)
        if strict_raw is not None and not isinstance(strict_raw, bool):
            raise ValueError(f"params.{prefix}.strict_attachment: must be a strict JSON boolean")


_TOPO_COMP_KINDS = ("gable_infill", "eave_trim", "edge_sweep", "component_array", "library_instance")
_TOPO_COMP_DOMAINS = ("face", "edge", "vertex")
_TOPO_COMP_PROFILES = ("rectangular", "stepped", "slab_cap")
_TOPO_COMP_ENDPOINT_POLICIES = ("include", "exclude", "ends_only")
_TOPO_COMP_EDGE_KINDS = frozenset({
    "MAIN_RIDGE", "HIP_RIDGE", "VALLEY", "EAVE", "INNER_EAVE", "GABLE_EDGE", "OCCLUDED_INTERSECTION",
})
_TOPO_COMP_ALLOWED_KEYS = frozenset({
    "kind", "attachment_domain", "target_ids", "target_edge_kinds",
    "material", "profile", "width", "height", "spacing", "endpoint_policy",
    "vertical_offset", "outward_offset", "mirror_x", "rotation_steps",
    "asset_id", "material_overrides", "strict_attachment",
})
_TOPO_COMP_ALLOWED_DOMAINS = {
    "gable_infill": frozenset({"face"}),
    "eave_trim": frozenset({"edge"}),
    "edge_sweep": frozenset({"edge"}),
    "component_array": frozenset({"edge"}),
    "library_instance": frozenset({"vertex", "edge"}),
}
_TOPO_COMP_DEFAULT_DOMAIN = {
    "gable_infill": "face",
    "eave_trim": "edge",
    "edge_sweep": "edge",
    "component_array": "edge",
    "library_instance": "vertex",
}
_TOPO_COMP_GABLE_KEYS = frozenset({"kind", "attachment_domain", "target_ids", "material", "strict_attachment"})
_TOPO_COMP_SWEEP_KEYS = frozenset({
    "kind", "attachment_domain", "target_ids", "target_edge_kinds",
    "material", "profile", "width", "height", "vertical_offset", "outward_offset", "strict_attachment",
})
_TOPO_COMP_ARRAY_GENERIC_KEYS = frozenset({
    "kind", "attachment_domain", "target_ids", "target_edge_kinds",
    "material", "profile", "width", "height", "spacing", "endpoint_policy",
    "vertical_offset", "outward_offset", "strict_attachment",
})
_TOPO_COMP_ARRAY_ASSET_KEYS = frozenset({
    "kind", "attachment_domain", "target_ids", "target_edge_kinds",
    "material", "spacing", "endpoint_policy", "vertical_offset", "outward_offset",
    "mirror_x", "rotation_steps", "asset_id", "material_overrides", "strict_attachment",
})
_TOPO_COMP_LIB_VERTEX_KEYS = frozenset({
    "kind", "attachment_domain", "target_ids",
    "material", "vertical_offset", "outward_offset", "mirror_x", "rotation_steps",
    "asset_id", "material_overrides", "strict_attachment",
})
_TOPO_COMP_LIB_EDGE_KEYS = frozenset({
    "kind", "attachment_domain", "target_ids", "target_edge_kinds",
    "material", "spacing", "endpoint_policy", "vertical_offset", "outward_offset",
    "mirror_x", "rotation_steps", "asset_id", "material_overrides", "strict_attachment",
})
MAX_TOPO_COMPONENT_SPECS = 16


def _allowed_topo_keys(kind_norm: str, domain_norm: str, has_asset: bool):
    if kind_norm == "gable_infill":
        return _TOPO_COMP_GABLE_KEYS
    if kind_norm in ("eave_trim", "edge_sweep"):
        return _TOPO_COMP_SWEEP_KEYS
    if kind_norm == "component_array":
        return _TOPO_COMP_ARRAY_ASSET_KEYS if has_asset else _TOPO_COMP_ARRAY_GENERIC_KEYS
    return _TOPO_COMP_LIB_EDGE_KEYS if domain_norm == "edge" else _TOPO_COMP_LIB_VERTEX_KEYS


def validate_roof_topology_components(params):
    has_s = "roof_topology_components" in params
    has_c = "roofTopologyComponents" in params
    if not (has_s or has_c):
        return
    if has_s and has_c:
        if params["roof_topology_components"] != params["roofTopologyComponents"]:
            raise ValueError("params.roof_topology_components: conflicting aliases")
        raw = params["roof_topology_components"]
    else:
        raw = params["roof_topology_components"] if has_s else params["roofTopologyComponents"]
    if raw is None:
        return
    if isinstance(raw, str):
        if raw.strip().lower() in ("none", ""):
            return
        raise ValueError("params.roof_topology_components: must be a JSON array of specs or 'none'")
    if not isinstance(raw, list):
        raise ValueError("params.roof_topology_components: must be a JSON array of specs or 'none'")
    if len(raw) > MAX_TOPO_COMPONENT_SPECS:
        raise ValueError(f"params.roof_topology_components: at most {MAX_TOPO_COMPONENT_SPECS} specs")

    gw = params.get("gable_walls")
    explicit_no_gable_walls = (gw is False) or (isinstance(gw, str) and gw.strip().lower() == "false")

    for i, item in enumerate(raw):
        prefix = f"roof_topology_components[{i}]"
        if not isinstance(item, dict):
            raise ValueError(f"params.{prefix}: must be an object")
        for k, v in item.items():
            if k not in _TOPO_COMP_ALLOWED_KEYS:
                raise ValueError(f"params.{prefix}.{k}: unknown key")
            if v is None:
                raise ValueError(f"params.{prefix}.{k}: explicit null is not allowed")

        kind = item.get("kind")
        if not isinstance(kind, str) or kind.strip().lower() not in _TOPO_COMP_KINDS:
            raise ValueError(f"params.{prefix}.kind: must be one of {_TOPO_COMP_KINDS}")
        kind_norm = kind.strip().lower()

        if explicit_no_gable_walls and kind_norm == "gable_infill":
            raise ValueError(f"params.{prefix}: gable_infill conflicts with explicit gable_walls=false")

        if "attachment_domain" in item:
            dom = item["attachment_domain"]
            if not isinstance(dom, str) or dom.strip().lower() not in _TOPO_COMP_DOMAINS:
                raise ValueError(f"params.{prefix}.attachment_domain: must be one of {_TOPO_COMP_DOMAINS}")
            dom_norm = dom.strip().lower()
        else:
            dom_norm = _TOPO_COMP_DEFAULT_DOMAIN[kind_norm]
        if dom_norm not in _TOPO_COMP_ALLOWED_DOMAINS[kind_norm]:
            raise ValueError(
                f"params.{prefix}.attachment_domain: '{dom_norm}' is not supported for kind '{kind_norm}'"
            )

        has_asset = "asset_id" in item
        if has_asset:
            aid = item["asset_id"]
            if not isinstance(aid, str) or not aid.strip():
                raise ValueError(f"params.{prefix}.asset_id: must be a non-empty string")
        if kind_norm == "library_instance" and not has_asset:
            raise ValueError(f"params.{prefix}.asset_id: library_instance requires non-empty asset_id")

        allowed_for_kind = _allowed_topo_keys(kind_norm, dom_norm, has_asset)
        for k in item:
            if k not in allowed_for_kind:
                raise ValueError(
                    f"params.{prefix}.{k}: parameter '{k}' is not consumed by kind '{kind_norm}' (domain={dom_norm})"
                )

        if "target_ids" in item:
            tids = item["target_ids"]
            if not isinstance(tids, list) or any(not isinstance(t, str) or not t.strip() for t in tids):
                raise ValueError(f"params.{prefix}.target_ids: must be a list of non-blank strings")
        if "target_edge_kinds" in item:
            teks = item["target_edge_kinds"]
            if not isinstance(teks, list) or any(not isinstance(t, str) or not t.strip() for t in teks):
                raise ValueError(f"params.{prefix}.target_edge_kinds: must be a list of non-blank strings")
            for t in teks:
                if t.strip().upper() not in _TOPO_COMP_EDGE_KINDS:
                    raise ValueError(f"params.{prefix}.target_edge_kinds: unknown EdgeKind '{t}'")

        material = None
        if "material" in item:
            mat = item["material"]
            if not isinstance(mat, str) or not mat.strip():
                raise ValueError(f"params.{prefix}.material: must be a non-empty string")
            material = mat.strip()

        profile_norm = "rectangular"
        if "profile" in item:
            prof = item["profile"]
            if not isinstance(prof, str) or prof.strip().lower() not in _TOPO_COMP_PROFILES:
                raise ValueError(f"params.{prefix}.profile: must be one of {_TOPO_COMP_PROFILES}")
            profile_norm = prof.strip().lower()
        # Phase 02.4.3-D.0 Task 0.4: NEVER bypass slab_cap check for bracketed [...] BlockStates!
        if profile_norm == "slab_cap" and material is not None:
            locked = "[" in material
            base_part = material.split("[", 1)[0].strip() if locked else material
            base_lower = (base_part if ":" in base_part else f"minecraft:{base_part}").lower()
            if locked and not base_lower.endswith("_slab"):
                raise ValueError(
                    f"params.{prefix}.profile: locked non-slab BlockState '{material}' conflicts with profile='slab_cap'"
                )
            if not base_lower.endswith("_slab") and base_lower in _NON_SLAB_BLOCKS:
                raise ValueError(
                    f"params.{prefix}.profile: material '{material}' has no slab variant for profile='slab_cap'"
                )

        if "endpoint_policy" in item:
            ep = item["endpoint_policy"]
            if not isinstance(ep, str) or ep.strip().lower() not in _TOPO_COMP_ENDPOINT_POLICIES:
                raise ValueError(f"params.{prefix}.endpoint_policy: must be one of {_TOPO_COMP_ENDPOINT_POLICIES}")
        for key, lo, hi in (("width", 1, 3), ("height", 1, 6), ("vertical_offset", -4, 4),
                            ("outward_offset", -2, 2), ("rotation_steps", 0, 3)):
            if key in item:
                v = item[key]
                if isinstance(v, bool) or not isinstance(v, int) or not (lo <= v <= hi):
                    raise ValueError(f"params.{prefix}.{key}: must be an integer in [{lo}, {hi}]")
        if "spacing" in item:
            sp = item["spacing"]
            if isinstance(sp, bool) or not isinstance(sp, (int, float)) or not (1.0 <= float(sp) <= 32.0):
                raise ValueError(f"params.{prefix}.spacing: must be in [1, 32]")
        for bkey in ("mirror_x", "strict_attachment"):
            if bkey in item and not isinstance(item[bkey], bool):
                raise ValueError(f"params.{prefix}.{bkey}: must be a strict JSON boolean")
        if "material_overrides" in item:
            mo = item["material_overrides"]
            if not isinstance(mo, dict):
                raise ValueError(f"params.{prefix}.material_overrides: must be a JSON object")
            for mk, mv in mo.items():
                if not isinstance(mk, str) or not mk.strip() or not isinstance(mv, str) or not mv.strip():
                    raise ValueError(f"params.{prefix}.material_overrides: keys and values must be non-empty strings")


_MULTI_TIER_RELATIONS = ("auto", "independent", "stacked", "composite", "penetrated_by_upper_host")


def validate_multi_tier_roof_contract(params):
    """Phase 02.4.3-D.0/D.1/D.2: Validate optional multi-tier roof relationship metadata."""
    for skey in ("roof_tier_id", "upper_host_id"):
        if skey in params:
            v = params[skey]
            if not isinstance(v, str) or not v.strip():
                raise ValueError(f"params.{skey}: must be a non-empty string")
    has_upper_list = False
    if "upper_host_ids" in params:
        ul = params["upper_host_ids"]
        if not isinstance(ul, list) or not ul or any(not isinstance(x, str) or not x.strip() for x in ul):
            raise ValueError("params.upper_host_ids: must be a non-empty list of non-empty strings")
        has_upper_list = True
    if "roof_tier_order" in params:
        v = params["roof_tier_order"]
        if isinstance(v, bool) or not isinstance(v, int) or not (1 <= v <= 16):
            raise ValueError("params.roof_tier_order: must be an integer in [1, 16]")
    mode = None
    if "roof_tier_relation" in params:
        v = params["roof_tier_relation"]
        if not isinstance(v, str) or v.strip().lower() not in _MULTI_TIER_RELATIONS:
            raise ValueError(f"params.roof_tier_relation: must be one of {_MULTI_TIER_RELATIONS}")
        mode = v.strip().lower()
    has_upper_host = (isinstance(params.get("upper_host_id"), str) and bool(params["upper_host_id"].strip())) or has_upper_list
    if mode == "penetrated_by_upper_host" and not has_upper_host:
        raise ValueError("params.upper_host_id: required when roof_tier_relation='penetrated_by_upper_host'")
    if mode == "independent" and has_upper_host:
        raise ValueError("params.upper_host_id: not allowed when roof_tier_relation='independent'")


_INTER_TIER_ALLOWED_KEYS_BY_KIND = {
    "colonnade": frozenset({"kind", "material", "spacing", "height", "vertical_offset", "outward_offset", "open_sides", "strict_attachment"}),
    "beam_ring": frozenset({"kind", "material", "height", "vertical_offset", "outward_offset", "open_sides", "strict_attachment"}),
    "junction_molding": frozenset({"kind", "material", "height", "vertical_offset", "outward_offset", "strict_attachment"}),
    "terrace_railing": frozenset({"kind", "material", "height", "vertical_offset", "outward_offset", "open_sides", "strict_attachment"}),
    "wall_cornice": frozenset({"kind", "material", "spacing", "vertical_offset", "outward_offset", "asset_id", "material_overrides", "target_sides", "rotation_steps", "mirror_x", "strict_attachment"}),
    "under_eave_array": frozenset({"kind", "material", "spacing", "vertical_offset", "outward_offset", "asset_id", "material_overrides", "target_roof_id", "target_sides", "rotation_steps", "mirror_x", "strict_attachment"}),
}
_INTER_TIER_VALID_CARDINALS = frozenset({"north", "south", "east", "west"})
MAX_INTER_TIER_ATTACHMENT_SPECS = 16


def validate_inter_tier_attachments(params):
    """Phase 02.4.3-E.0 Task 0.7: Strict per-kind capability matrix for params.inter_tier_attachments."""
    if "inter_tier_attachments" not in params:
        return
    raw = params["inter_tier_attachments"]
    if raw is None:
        raise ValueError("params.inter_tier_attachments: must be a list of attachment objects or 'none', not null")
    if isinstance(raw, str):
        if raw.strip().lower() in ("none", ""):
            return
        raise ValueError("params.inter_tier_attachments: must be a list of attachment objects or 'none'")
    if not isinstance(raw, list):
        raise ValueError("params.inter_tier_attachments: must be a list of attachment objects")
    if len(raw) > MAX_INTER_TIER_ATTACHMENT_SPECS:
        raise ValueError(f"params.inter_tier_attachments: at most {MAX_INTER_TIER_ATTACHMENT_SPECS} specs allowed")
    for idx, item in enumerate(raw):
        prefix = f"inter_tier_attachments[{idx}]"
        if not isinstance(item, dict):
            raise ValueError(f"params.{prefix}: must be an object")
        kind_raw = item.get("kind")
        if not isinstance(kind_raw, str) or not kind_raw.strip():
            raise ValueError(f"params.{prefix}.kind: must be a non-empty string")
        kind = kind_raw.strip().lower()
        if kind not in _INTER_TIER_ALLOWED_KEYS_BY_KIND:
            raise ValueError(f"params.{prefix}.kind: unsupported kind '{kind_raw}'")
        allowed = _INTER_TIER_ALLOWED_KEYS_BY_KIND[kind]
        for k, v in item.items():
            if k not in allowed:
                raise ValueError(f"params.{prefix}.{k}: key '{k}' is not supported for attachment kind '{kind}'")
            if v is None:
                raise ValueError(f"params.{prefix}.{k}: must not be null")
        if "material" in item and (not isinstance(item["material"], str) or not item["material"].strip()):
            raise ValueError(f"params.{prefix}.material: must be a non-empty string")
        if "asset_id" in item and (not isinstance(item["asset_id"], str) or not item["asset_id"].strip()):
            raise ValueError(f"params.{prefix}.asset_id: must be a non-empty string")
        if "target_roof_id" in item and (not isinstance(item["target_roof_id"], str) or not item["target_roof_id"].strip()):
            raise ValueError(f"params.{prefix}.target_roof_id: must be a non-empty string")
        if "target_sides" in item:
            ts_list = item["target_sides"]
            if not isinstance(ts_list, list):
                raise ValueError(f"params.{prefix}.target_sides: must be a list of cardinal directions")
            for s in ts_list:
                if not isinstance(s, str) or s.strip().lower() not in _INTER_TIER_VALID_CARDINALS:
                    raise ValueError(f"params.{prefix}.target_sides: invalid cardinal direction '{s}'")
        if "spacing" in item:
            sp = item["spacing"]
            min_sp = 2 if kind == "colonnade" else 1
            if isinstance(sp, bool) or not isinstance(sp, int) or not (min_sp <= sp <= 16):
                raise ValueError(f"params.{prefix}.spacing: must be an integer in [{min_sp}, 16]")
        if "height" in item:
            h = item["height"]
            max_h = 4 if kind in ("junction_molding", "terrace_railing") else 12
            if isinstance(h, bool) or not isinstance(h, int) or not (1 <= h <= max_h):
                raise ValueError(f"params.{prefix}.height: must be an integer in [1, {max_h}]")
        if "vertical_offset" in item:
            vo = item["vertical_offset"]
            if isinstance(vo, bool) or not isinstance(vo, int) or not (-4 <= vo <= 4):
                raise ValueError(f"params.{prefix}.vertical_offset: must be an integer in [-4, 4]")
        if "outward_offset" in item:
            oo = item["outward_offset"]
            if isinstance(oo, bool) or not isinstance(oo, int) or not (-2 <= oo <= 2):
                raise ValueError(f"params.{prefix}.outward_offset: must be an integer in [-2, 2]")
        if "rotation_steps" in item:
            rs = item["rotation_steps"]
            if isinstance(rs, bool) or not isinstance(rs, int) or not (0 <= rs <= 3):
                raise ValueError(f"params.{prefix}.rotation_steps: must be an integer in [0, 3]")
        for bkey in ("mirror_x", "strict_attachment"):
            if bkey in item and not isinstance(item[bkey], bool):
                raise ValueError(f"params.{prefix}.{bkey}: must be a boolean")
        if "material_overrides" in item:
            mo = item["material_overrides"]
            if not isinstance(mo, dict):
                raise ValueError(f"params.{prefix}.material_overrides: must be an object")
            for mk, mv in mo.items():
                if not isinstance(mk, str) or not mk.strip() or not isinstance(mv, str) or not mv.strip():
                    raise ValueError(f"params.{prefix}.material_overrides: keys and values must be non-empty strings")
        if "open_sides" in item:
            os_list = item["open_sides"]
            if not isinstance(os_list, list):
                raise ValueError(f"params.{prefix}.open_sides: must be a list of cardinal directions")
            for s in os_list:
                if not isinstance(s, str) or s.strip().lower() not in _INTER_TIER_VALID_CARDINALS:
                    raise ValueError(f"params.{prefix}.open_sides: invalid cardinal direction '{s}'")


def validate_roof_profile(params):
    validate_roof_corner_lift(params)
    validate_roof_ridge_components(params)
    validate_roof_topology_components(params)
    validate_multi_tier_roof_contract(params)
    validate_inter_tier_attachments(params)
    if any(k in params for k in ("roof_voxel_resolution", "roofVoxelResolution")):
        _selected(params, "roof_voxel_resolution")
    if any(k in params for k in ("roof_seam_fill", "roofSeamFill")):
        _selected(params, "roof_seam_fill")
    if not any(k in params for k in ("roof_profile_exponent", "roofProfileExponent", "roof_profile_knots", "roofProfileKnots",
                                     "roof_slope_profile", "roofSlopeProfile")):
        return
    present, mode, mode_rank = _selected(params, "roof_slope_profile")
    has_exp, exponent, exp_rank = _selected(params, "roof_profile_exponent")
    has_knots, knots, knots_rank = _selected(params, "roof_profile_knots")
    if present and has_exp and mode != "power" and mode_rank > exp_rank and exp_rank < 3:
        has_exp, exponent, exp_rank = False, None, -1
    if present and has_knots and mode != "piecewise_linear" and mode_rank > knots_rank and knots_rank < 3:
        has_knots, knots, knots_rank = False, None, -1
    mode = mode if present else ""
    if not (has_exp or has_knots or mode in ("power", "piecewise_linear")):
        return
    if has_exp and mode != "power":
        raise ValueError("params.roof_profile_exponent: requires roof_slope_profile=power")
    if has_knots and mode != "piecewise_linear":
        raise ValueError("params.roof_profile_knots: requires roof_slope_profile=piecewise_linear")
    if mode == "power":
        if not has_exp:
            raise ValueError("params.roof_profile_exponent: must be a finite JSON number")
        if not 0 < exponent <= MAX_EXPONENT:
            raise ValueError("params.roof_profile_exponent: must be in (0,32]")
        return
    if not has_knots:
        raise ValueError("params.roof_profile_knots: must contain 2..64 pairs")
    previous = None
    for i, pair in enumerate(knots):
        path = f"roof_profile_knots[{i}]"
        t, h = pair[0], pair[1]
        if not (0 <= t <= 1 and 0 <= h <= 1):
            raise ValueError(f"params.{path}: coordinates must be in [0,1]")
        if previous is not None and (t <= previous[0] or h < previous[1]):
            raise ValueError(f"params.{path}: progress must strictly increase; height must not decrease")
        previous = t, h
    if knots[0] != [0.0, 0.0] or knots[-1] != [1.0, 1.0]:
        raise ValueError("params.roof_profile_knots: endpoints must be (0,0) and (1,1); no repair/smoothing")


def profile_json_properties():
    """Open component params schema; semantic constraints also checked at validation."""
    return {
        "roof_slope_profile": {"type": "string", "description": "linear|curved|thai|gothic|power|piecewise_linear; geometry operation, never culture inference"},
        "roof_profile_exponent": {"type": "number", "exclusiveMinimum": 0, "maximum": MAX_EXPONENT},
        "roof_profile_knots": {"type": "array", "minItems": 2, "maxItems": MAX_KNOTS,
            "items": {"type": "array", "minItems": 2, "maxItems": 2,
                      "items": {"type": "number", "minimum": 0, "maximum": 1}},
            "description": "Strictly increasing progress, nondecreasing height; exact (0,0)/(1,1) endpoints"},
        "corner_lift": {"type": "number", "minimum": 0, "maximum": MAX_CORNER_LIFT,
            "description": "Local upturned corner lift in blocks on single-layer rectangular HIP/PYRAMID roofs; 0 preserves base surface"},
        "corner_lift_extent": {"type": "number", "exclusiveMinimum": 0, "maximum": MAX_CORNER_LIFT_EXTENT,
            "description": "Fraction of roof half-span affected by corner lift (default 0.35; requires corner_lift)"},
        "corner_lift_exponent": {"type": "number", "exclusiveMinimum": 0, "maximum": MAX_CORNER_LIFT_EXPONENT,
            "description": "Decay curvature from outer convex corner inward (default 2.0; requires corner_lift)"},
        "roof_voxel_resolution": {"type": "string", "enum": ["integer", "half_block"],
            "description": "Surface quantization mode: integer (default) or half_block (slab/stair half-step surface on GABLE/HIP/PYRAMID)"},
        "roof_seam_fill": {"type": "boolean",
            "description": "Explicit opt-in to bridge steep vertical steps exceeding authored roof_thickness with minimal riser cells"},
        "roof_ridge_components": {
            "description": "Optional topology-bound roof ridge components (never auto-inserted; pass 'none', false, or omit for bare roofs)",
            "oneOf": [
                {"type": "string", "enum": ["none"]},
                {"type": "boolean", "enum": [False]},
                {
                    "type": "array",
                    "maxItems": MAX_RIDGE_COMPONENT_SPECS,
                    "items": {
                        "type": "object",
                        "required": ["role"],
                        "additionalProperties": False,
                        "properties": {
                            "role": {"type": "string", "enum": list(_RIDGE_ROLES)},
                            "material": {"type": "string"},
                            "cap_material": {"type": "string"},
                            "placement_mode": {"type": "string", "enum": list(_RIDGE_PLACEMENT_MODES)},
                            "spacing": {"type": "number", "minimum": MIN_RIDGE_SPACING, "maximum": MAX_RIDGE_SPACING},
                            "height": {"type": "integer", "minimum": 1, "maximum": MAX_RIDGE_HEIGHT},
                            "width": {"type": "integer", "minimum": 1, "maximum": MAX_RIDGE_WIDTH},
                            "profile": {"type": "string", "enum": list(_RIDGE_PROFILES)},
                            "end_style": {"type": "string", "enum": list(_RIDGE_END_STYLES)},
                            "strict_attachment": {"type": "boolean"},
                            "target_edges": {"type": "array", "items": {"type": "string"}},
                            "target_edge_kinds": {"type": "array", "items": {"type": "string"}},
                        },
                    },
                },
            ],
        },
        "roof_topology_components": {
            "description": "Optional generic topology-bound architectural components (gable_infill, eave_trim, edge_sweep, component_array, library_instance; never auto-inserted; pass 'none' or omit for bare roofs)",
            "oneOf": [
                {"type": "string", "enum": ["none"]},
                {
                    "type": "array",
                    "maxItems": MAX_TOPO_COMPONENT_SPECS,
                    "items": {
                        "type": "object",
                        "required": ["kind"],
                        "additionalProperties": False,
                        "properties": {
                            "kind": {"type": "string", "enum": list(_TOPO_COMP_KINDS)},
                            "attachment_domain": {"type": "string", "enum": list(_TOPO_COMP_DOMAINS)},
                            "target_ids": {"type": "array", "items": {"type": "string"}},
                            "target_edge_kinds": {"type": "array", "items": {"type": "string"}},
                            "material": {"type": "string"},
                            "profile": {"type": "string", "enum": list(_TOPO_COMP_PROFILES)},
                            "width": {"type": "integer", "minimum": 1, "maximum": 3},
                            "height": {"type": "integer", "minimum": 1, "maximum": 6},
                            "spacing": {"type": "number", "minimum": 1.0, "maximum": 32.0},
                            "endpoint_policy": {"type": "string", "enum": list(_TOPO_COMP_ENDPOINT_POLICIES)},
                            "vertical_offset": {"type": "integer", "minimum": -4, "maximum": 4},
                            "outward_offset": {"type": "integer", "minimum": -2, "maximum": 2},
                            "mirror_x": {"type": "boolean"},
                            "rotation_steps": {"type": "integer", "minimum": 0, "maximum": 3},
                            "asset_id": {"type": "string"},
                            "material_overrides": {"type": "object", "additionalProperties": {"type": "string"}},
                            "strict_attachment": {"type": "boolean"},
                        },
                    },
                },
            ],
        },
        "roof_tier_id": {
            "type": "string",
            "description": "Optional identifier for a roof tier in an explicit multi-tier composition (never auto-inserted)",
        },
        "roof_tier_order": {
            "type": "integer",
            "minimum": 1,
            "maximum": 16,
            "description": "Optional 1-based vertical tier order (increasing with elevation; lower tier < upper tier)",
        },
        "roof_tier_relation": {
            "type": "string",
            "enum": list(_MULTI_TIER_RELATIONS),
            "description": "Optional relationship of this roof to other tiers: auto|independent|stacked|composite|penetrated_by_upper_host",
        },
        "upper_host_id": {
            "type": "string",
            "description": "Optional component_id of the structural upper mass host penetrating this lower roof (required when roof_tier_relation='penetrated_by_upper_host')",
        },
        "upper_host_ids": {
            "type": "array",
            "items": {"type": "string"},
            "description": "Optional list of structural upper mass host IDs penetrating this lower roof (supports multi-tower penetration)",
        },
        "inter_tier_attachments": {
            "description": "Optional explicit inter-tier architectural attachments (colonnade, beam_ring, junction_molding, terrace_railing, wall_cornice, under_eave_array; never auto-inserted; pass 'none' or omit when not needed)",
            "oneOf": [
                {"type": "string", "enum": ["none"]},
                {
                    "type": "array",
                    "maxItems": MAX_INTER_TIER_ATTACHMENT_SPECS,
                    "items": {
                        "type": "object",
                        "required": ["kind"],
                        "additionalProperties": False,
                        "properties": {
                            "kind": {"type": "string", "enum": sorted(_INTER_TIER_ALLOWED_KEYS_BY_KIND.keys())},
                            "material": {"type": "string"},
                            "spacing": {"type": "integer", "minimum": 1, "maximum": 16},
                            "height": {"type": "integer", "minimum": 1, "maximum": 12},
                            "vertical_offset": {"type": "integer", "minimum": -4, "maximum": 4},
                            "outward_offset": {"type": "integer", "minimum": -2, "maximum": 2},
                            "asset_id": {"type": "string"},
                            "material_overrides": {"type": "object", "additionalProperties": {"type": "string"}},
                            "target_roof_id": {"type": "string"},
                            "target_sides": {"type": "array", "items": {"type": "string", "enum": ["north", "south", "east", "west"]}},
                            "open_sides": {"type": "array", "items": {"type": "string", "enum": ["north", "south", "east", "west"]}},
                            "rotation_steps": {"type": "integer", "minimum": 0, "maximum": 3},
                            "mirror_x": {"type": "boolean"},
                            "strict_attachment": {"type": "boolean"},
                        },
                    },
                },
            ],
        },
    }
