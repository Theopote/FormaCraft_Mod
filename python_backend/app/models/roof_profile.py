"""Mathematical roof parameter validation; never infers style or repairs a design."""
import math

MAX_KNOTS = 64
MAX_EXPONENT = 32.0
PROFILE_FIELDS = ("roof_slope_profile", "roof_profile_exponent", "roof_profile_knots")
PROFILE_ALIASES = dict(zip(PROFILE_FIELDS, ("roofSlopeProfile", "roofProfileExponent", "roofProfileKnots")))


def _number(value, path):
    try:
        finite = not isinstance(value, bool) and isinstance(value, (int, float)) and math.isfinite(value)
    except OverflowError:
        finite = False
    if not finite:
        raise ValueError(f"params.{path}: must be a finite JSON number")
    return float(value)


def _selected(params, key):
    sources = params.get("design_sources") or {}
    if not isinstance(sources, dict):
        sources = {}
    ranks = {"USER_EXPLICIT": 4, "AI_PLANNED": 3, "COMPILER_INFERRED": 1, "DERIVED_GEOMETRY": 1, "TECHNICAL_DEFAULT": 0}
    candidates = [(ranks.get(str(sources.get(k, "")).upper(), 3), k, params[k])
                  for k in (key, PROFILE_ALIASES[key]) if k in params]
    if not candidates:
        return False, None
    rank = max(r for r, _, _ in candidates)
    values = [v for r, _, v in candidates if r == rank]
    if any(v != values[0] for v in values[1:]):
        raise ValueError(f"params.{key}: conflicting aliases")
    return True, values[0]


def validate_roof_profile(params):
    if not any(k in params for k in ("roof_profile_exponent", "roofProfileExponent", "roof_profile_knots", "roofProfileKnots")) and not any(
            str(params.get(k, "")).strip().lower() in ("power", "piecewise_linear") for k in ("roof_slope_profile", "roofSlopeProfile")):
        return  # Existing legacy fields keep their established Java validation path.
    present, mode = _selected(params, "roof_slope_profile")
    has_exp, exponent = _selected(params, "roof_profile_exponent")
    has_knots, knots = _selected(params, "roof_profile_knots")
    mode = str(mode).strip().lower() if present else ""
    if not (has_exp or has_knots or mode in ("power", "piecewise_linear")):
        return
    if has_exp and mode != "power":
        raise ValueError("params.roof_profile_exponent: requires roof_slope_profile=power")
    if has_knots and mode != "piecewise_linear":
        raise ValueError("params.roof_profile_knots: requires roof_slope_profile=piecewise_linear")
    if mode == "power":
        exponent = _number(exponent, "roof_profile_exponent")
        if not 0 < exponent <= MAX_EXPONENT:
            raise ValueError("params.roof_profile_exponent: must be in (0,32]")
        return
    if not isinstance(knots, list) or not 2 <= len(knots) <= MAX_KNOTS:
        raise ValueError("params.roof_profile_knots: must contain 2..64 pairs")
    previous = None
    for i, pair in enumerate(knots):
        path = f"roof_profile_knots[{i}]"
        if not isinstance(pair, list) or len(pair) != 2:
            raise ValueError(f"params.{path}: must be a pair")
        t, h = (_number(v, path + f"[{j}]") for j, v in enumerate(pair))
        if not (0 <= t <= 1 and 0 <= h <= 1):
            raise ValueError(f"params.{path}: coordinates must be in [0,1]")
        if previous is not None and (t <= previous[0] or h < previous[1]):
            raise ValueError(f"params.{path}: progress must strictly increase; height must not decrease")
        previous = t, h
    if knots[0] != [0, 0] or knots[-1] != [1, 1]:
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
    }
