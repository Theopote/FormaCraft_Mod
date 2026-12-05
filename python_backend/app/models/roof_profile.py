"""Mathematical roof parameter validation; never infers style or repairs a design."""
import math

MAX_KNOTS = 64
MAX_EXPONENT = 32.0
MAX_CORNER_LIFT = 16.0
MAX_CORNER_LIFT_EXTENT = 0.95
MAX_CORNER_LIFT_EXPONENT = 16.0
PROFILE_FIELDS = (
    "roof_slope_profile", "roof_profile_exponent", "roof_profile_knots",
    "corner_lift", "corner_lift_extent", "corner_lift_exponent",
    "roof_voxel_resolution", "roof_seam_fill",
)
PROFILE_ALIASES = dict(zip(PROFILE_FIELDS, (
    "roofSlopeProfile", "roofProfileExponent", "roofProfileKnots",
    "cornerLift", "cornerLiftExtent", "cornerLiftExponent",
    "roofVoxelResolution", "roofSeamFill",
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


def validate_roof_profile(params):
    validate_roof_corner_lift(params)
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
    }
