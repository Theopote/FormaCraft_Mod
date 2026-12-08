"""Phase 02.4.3-E.1.1 Real LLM Architectural Design Evaluation Harness.

Strictly distinguishes five honest execution / evidence modes:
  - ``SYNTHETIC_HARNESS_TEST``: Synthetic fixture check of harness plumbing only.
  - ``OFFLINE_REPLAY``: Deterministic replay of saved raw LLM responses through real
    production JSON parsing, normalization, capability validation, and Java compilation.
  - ``LIVE_ONLINE``: Real online LLM provider calls (``smoke`` = 12 cases, ``full`` = 48 cases)
    with hard request/repair/cost budgets and real production pipeline execution.
  - ``NOT_EXECUTED``: Missing credentials, replay file, or runtime preconditions.
  - ``NOT_EVALUATED``: Missing hard-constraint checker or missing quality scoring evidence.

Never silently degrades an online mode to synthetic/offline replay, never fabricates
unknown model pricing, and never assigns a hardcoded 80-point score.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

ROOT = Path(__file__).resolve().parents[2]
PYTHON_BACKEND = ROOT / "python_backend"
if str(PYTHON_BACKEND) not in sys.path:
    sys.path.insert(0, str(PYTHON_BACKEND))

from app.models.request import BuildRequest
from app.models.roof_profile import validate_roof_profile
from app.services.generation_capability import (
    architectural_capabilities,
    evaluate_capability,
)
from app.services.llm_plan_normalization import _normalize_llm_plan_output
from app.services.llm_plan_system_prompt import build_llm_plan_system_prompt

DATASET_PATH = Path(__file__).resolve().parent / "e1_architectural_eval_dataset.json"
DEFAULT_REPLAY_PATH = Path(__file__).resolve().parent / "fixtures" / "e1_saved_responses.json"

EXECUTION_MODES = frozenset({
    "SYNTHETIC_HARNESS_TEST",
    "OFFLINE_REPLAY",
    "LIVE_ONLINE",
    "NOT_EXECUTED",
    "NOT_EVALUATED",
})

SCORING_SOURCES = frozenset({
    "AUTOMATIC_GEOMETRY",
    "HUMAN_REVIEW",
    "VISION_REVIEW",
    "SYNTHETIC_TEST_SCORE",
    "NOT_EVALUATED",
})

# Task 5 (E.1) / Task 3 (E.1.1): 100-point architectural quality rubric.
QUALITY_WEIGHTS: Dict[str, int] = {
    "user_intent_fidelity": 25,
    "spatial_functional_rationality": 20,
    "massing_proportion_composition": 15,
    "facade_roof_detail": 15,
    "material_harmony": 10,
    "component_composition_creativity": 10,
    "generation_efficiency": 5,
}
assert sum(QUALITY_WEIGHTS.values()) == 100

# Failure taxonomy (A-I).
FAILURE_CATEGORIES: Dict[str, str] = {
    "A": "LLM understanding error",
    "B": "Prompt capability description error",
    "C": "Schema or Normalizer error",
    "D": "Java capability gap",
    "E": "Java geometry execution error",
    "F": "Player asset contract error",
    "G": "Repair process error",
    "H": "Insufficient architectural quality",
    "I": "External API or runtime environment failure",
}

# Known USD pricing per 1M tokens (input, output). Unknown models MUST NOT fabricate cost.
KNOWN_MODEL_PRICING_PER_1M: Dict[str, Tuple[float, float]] = {
    "gpt-4o-mini": (0.15, 0.60),
    "gpt-4o": (2.50, 10.00),
    "deepseek-chat": (0.27, 1.10),
    "gemini-2.0-flash": (0.10, 0.40),
}

ProviderFn = Callable[[str, str, Dict[str, Any]], Dict[str, Any]]
JavaCompilerFn = Callable[[Dict[str, Any]], Dict[str, Any]]


def load_dataset(path: Path = DATASET_PATH) -> Dict[str, Any]:
    data = json.loads(path.read_text(encoding="utf-8"))
    cases = data.get("cases", [])
    if len(cases) != 48:
        raise ValueError(f"Expected 48 evaluation cases, got {len(cases)}")
    return data


def select_cases(dataset: Dict[str, Any], mode: str, max_requests: int) -> List[Dict[str, Any]]:
    """Selects cases honestly by mode: smoke=12 smoke cases, full=all 48 cases, capped by max_requests."""
    cases = dataset["cases"]
    if mode in ("smoke", "synthetic-test"):
        selected = [c for c in cases if c.get("smoke")]
    elif mode == "full":
        selected = list(cases)
    else:
        selected = list(cases)
    limit = max(0, int(max_requests))
    return selected[:limit]


def estimate_cost_usd(model: str, token_usage: Optional[Dict[str, Any]]) -> Tuple[Optional[float], str]:
    """Returns (cost_usd, cost_status). Never fabricates pricing for unknown models."""
    if not token_usage or not isinstance(token_usage, dict):
        return None, "NO_TOKEN_USAGE"
    key = (model or "").strip().lower()
    pricing = KNOWN_MODEL_PRICING_PER_1M.get(key)
    if pricing is None:
        return None, "UNKNOWN_MODEL_PRICE"
    prompt_toks = int(token_usage.get("prompt_tokens") or 0)
    comp_toks = int(token_usage.get("completion_tokens") or 0)
    cost = (prompt_toks / 1_000_000.0) * pricing[0] + (comp_toks / 1_000_000.0) * pricing[1]
    return round(cost, 6), "ESTIMATED"


def classify_failure(diagnostic_code: str, stage: str, *, hard_passed: bool = False) -> str:
    """Maps a failure stage + diagnostic code to exact failure category A-I."""
    code = (diagnostic_code or "").upper()
    st = (stage or "").lower()
    if st in ("api", "env", "timeout", "auth", "budget"):
        return "I"
    if st in ("json_parse", "llm_intent"):
        return "A"
    if st == "prompt_catalog":
        return "B"
    if st in ("schema", "normalizer"):
        return "C"
    if "ASSET" in code or "COMPONENT_UNSUPPORTED" in code:
        return "F"
    if st == "repair":
        return "G"
    if code in ("UNSUPPORTED_DOUBLE_EAVE", "E_ROOF_INTERSECTION_INCOMPLETE"):
        return "D"
    if code.startswith(("E_ROOF_", "E_MASS_", "E_FLAT_ROOF_", "E_NET_HEIGHT_", "E_EMPTY_COMPILE")):
        return "E"
    if hard_passed:
        return "H"
    return "E"


# ---------------------------------------------------------------------------
# Task 2: Complete Hard Constraint Checker Registry (all 48 dataset keys)
# ---------------------------------------------------------------------------

def _comps_of(plan: Dict[str, Any]) -> List[Dict[str, Any]]:
    comps = plan.get("components")
    return [c for c in comps if isinstance(c, dict)] if isinstance(comps, list) else []


def _all_attachments(comps: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    out: List[Dict[str, Any]] = []
    for c in comps:
        params = c.get("params") or {}
        for key in ("inter_tier_attachments", "roof_topology_components", "roof_ridge_components"):
            items = params.get(key)
            if isinstance(items, list):
                for it in items:
                    if isinstance(it, dict):
                        out.append(it)
    return out


def _primary_mass(comps: List[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
    for c in comps:
        if str(c.get("component_type", "")).upper() in ("MASS_MAIN", "TOWER"):
            return c
    return comps[0] if comps else None


def _check_width(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    mass = _primary_mass(_comps_of(plan))
    actual = int(((mass or {}).get("dimensions") or {}).get("width") or 0)
    ok = actual == int(expected)
    return ok, f"width: expected={expected} actual={actual}"


def _check_depth(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    mass = _primary_mass(_comps_of(plan))
    actual = int(((mass or {}).get("dimensions") or {}).get("depth") or 0)
    ok = actual == int(expected)
    return ok, f"depth: expected={expected} actual={actual}"


def _check_min_floors(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    comps = _comps_of(plan)
    best = 0
    for c in comps:
        params = c.get("params") or {}
        fc = params.get("floor_count") or params.get("floors") or 0
        try:
            best = max(best, int(fc))
        except (TypeError, ValueError):
            pass
    # Also allow distinct vertical mass/roof tiers to satisfy floor count
    y_levels = {int((c.get("relative_position") or {}).get("y") or 0) for c in comps if str(c.get("component_type", "")).upper().startswith("MASS")}
    best = max(best, len(y_levels))
    return best >= int(expected), f"min_floors: actual={best} required>={expected}"


def _check_roof_type(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    want = str(expected).strip().lower()
    comps = _comps_of(plan)
    if want == "none":
        has_roof_comp = any(str(c.get("component_type", "")).upper() == "ROOF" for c in comps)
        has_sloped = any(str((c.get("params") or {}).get("roof_type", "none")).lower() not in ("", "none", "flat") for c in comps)
        return (not has_roof_comp and not has_sloped), f"roof_type=none: has_roof_comp={has_roof_comp} has_sloped={has_sloped}"
    found = [str((c.get("params") or {}).get("roof_type", "")).lower() for c in comps]
    ok = any(want in rt for rt in found if rt)
    return ok, f"roof_type: expected={want} found={found}"


def _check_forbid_legacy_double_eave(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "forbid_legacy_double_eave: skipped"
    for c in _comps_of(plan):
        params = c.get("params") or {}
        rt = str(params.get("roof_type", "")).lower()
        if rt == "double_eave" or params.get("double_eave") is True:
            return False, "forbidden_legacy_double_eave_used"
    return True, "forbid_legacy_double_eave: ok"


def _check_min_roof_tiers(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    roofs = [c for c in _comps_of(plan) if str(c.get("component_type", "")).upper() == "ROOF"]
    # Require distinct roof components AND distinct tier orders or vertical elevations
    tier_markers = set()
    for idx, r in enumerate(roofs):
        p = r.get("params") or {}
        tier_ord = p.get("roof_tier_order")
        ry = (r.get("relative_position") or {}).get("y")
        tier_markers.add((tier_ord if tier_ord is not None else idx, ry))
    ok = len(roofs) >= int(expected) and len(tier_markers) >= int(expected)
    return ok, f"min_roof_tiers: roofs={len(roofs)} distinct_tiers={len(tier_markers)} required>={expected}"


def _check_plan_type(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    want = str(expected).strip().lower()
    comps = _comps_of(plan)
    found = [str((c.get("params") or {}).get("plan_type", "")).lower() for c in comps]
    ok = any(pt == want for pt in found)
    return ok, f"plan_type: expected={want} found={found}"


def _check_require_windows(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "require_windows: false"
    comps = _comps_of(plan)
    plan_ok = any(str(c.get("component_type", "")).upper() == "FACADE_WINDOWS" for c in comps)
    geom_ok = True if geom is None else bool(geom.get("has_glass", False))
    return (plan_ok and geom_ok), f"require_windows: plan={plan_ok} geom_glass={geom_ok}"


def _check_no_windows(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "no_windows: false"
    comps = _comps_of(plan)
    has_win = any(str(c.get("component_type", "")).upper() == "FACADE_WINDOWS" for c in comps)
    geom_glass = False if geom is None else bool(geom.get("has_glass", False))
    return (not has_win and not geom_glass), f"no_windows: has_win={has_win} geom_glass={geom_glass}"


def _check_require_attachment_kind(kind_name: str, expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, f"require_{kind_name}: false"
    atts = _all_attachments(_comps_of(plan))
    ok = any(str(a.get("kind", "")).lower() == kind_name for a in atts)
    return ok, f"require_{kind_name}: found={ok}"


def _check_use_player_asset(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "use_player_asset: false"
    atts = _all_attachments(_comps_of(plan))
    ok = any(bool(a.get("asset_id")) for a in atts)
    return ok, f"use_player_asset: found_asset_id={ok}"


def _check_locked_block(param_key: str, expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    want = str(expected).strip().lower()
    comps = _comps_of(plan)
    found_vals = [str((c.get("params") or {}).get(param_key, "")).lower() for c in comps if (c.get("params") or {}).get(param_key)]
    plan_ok = any(want in v for v in found_vals)
    geom_ok = True
    if geom is not None and isinstance(geom.get("block_counts"), dict):
        geom_ok = any(want in blk.lower() for blk in geom["block_counts"].keys())
    return (plan_ok and geom_ok), f"locked_{param_key}: expected={want} plan={plan_ok} geom={geom_ok}"


def _check_forbid_wood(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "forbid_wood: false"
    wood_tokens = ("planks", "_log", "_wood")
    for c in _comps_of(plan):
        blob = json.dumps(c.get("params") or {}, ensure_ascii=False).lower()
        if any(tok in blob for tok in wood_tokens):
            return False, "forbid_wood: wood material found in plan params"
    if geom is not None and geom.get("has_wood"):
        return False, "forbid_wood: wood blocks found in compiled geometry"
    return True, "forbid_wood: ok"


def _check_penetrated_lower_roof(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "penetrated_lower_roof: false"
    for c in _comps_of(plan):
        p = c.get("params") or {}
        if str(c.get("component_type", "")).upper() == "ROOF":
            if p.get("upper_host_id") or p.get("upper_host_ids") or str(p.get("roof_tier_relation", "")).lower() == "penetrated_by_upper_host":
                return True, "penetrated_lower_roof: ok"
    return False, "penetrated_lower_roof: missing upper_host_id/penetrated_by_upper_host"


def _check_csg_subtract(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "csg_subtract: false"
    for c in _comps_of(plan):
        p = c.get("params") or {}
        if str(p.get("mass_operation", "")).lower() == "subtract":
            return True, "csg_subtract: ok"
        for m in (p.get("masses") or []):
            if isinstance(m, dict) and str(m.get("operation") or m.get("op") or "").lower() == "subtract":
                return True, "csg_subtract: ok"
    return False, "csg_subtract: missing subtract operation"


def _check_require_stairs(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "require_stairs: false"
    comps = _comps_of(plan)
    plan_ok = any(
        "STAIR" in str(c.get("component_type", "")).upper()
        or str((c.get("params") or {}).get("extrude_mode", "")).lower() == "stair"
        or any("stair" in str(f).lower() for f in (c.get("features") or []))
        for c in comps
    )
    geom_ok = True if geom is None else bool(geom.get("has_stairs", False))
    return (plan_ok and geom_ok), f"require_stairs: plan={plan_ok} geom={geom_ok}"


def _check_composite_roof(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "composite_roof: false"
    roofs = [c for c in _comps_of(plan) if str(c.get("component_type", "")).upper() == "ROOF"]
    ok = len(roofs) >= 2
    return ok, f"composite_roof: roofs={len(roofs)}"


def _check_roof_slope_profile(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    want = str(expected).strip().lower()
    found = [str((c.get("params") or {}).get("roof_slope_profile", "")).lower() for c in _comps_of(plan)]
    return any(want == f for f in found), f"roof_slope_profile: expected={want} found={found}"


def _check_roof_corner_lift(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "roof_corner_lift: false"
    ok = any(float((c.get("params") or {}).get("roof_corner_lift") or 0) > 0 for c in _comps_of(plan))
    return ok, f"roof_corner_lift: ok={ok}"


def _check_target_sides(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    want = {str(s).lower() for s in (expected if isinstance(expected, list) else [expected])}
    for a in _all_attachments(_comps_of(plan)):
        ts = a.get("target_sides")
        if isinstance(ts, list) and want.issubset({str(x).lower() for x in ts}):
            return True, f"target_sides: matched {sorted(want)}"
    return False, f"target_sides: expected {sorted(want)} not found"


def _check_open_sides(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    want = {str(s).lower() for s in (expected if isinstance(expected, list) else [expected])}
    for a in _all_attachments(_comps_of(plan)):
        os_val = a.get("open_sides")
        if isinstance(os_val, list) and want.issubset({str(x).lower() for x in os_val}):
            return True, f"open_sides: matched {sorted(want)}"
    return False, f"open_sides: expected {sorted(want)} not found"


def _check_require_foundation(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "require_foundation: false"
    ok = any(str(c.get("component_type", "")).upper() == "FOUNDATION" for c in _comps_of(plan))
    return ok, f"require_foundation: {ok}"


def _check_foundation_height(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    for c in _comps_of(plan):
        if str(c.get("component_type", "")).upper() == "FOUNDATION":
            h = int((c.get("dimensions") or {}).get("height") or 0)
            if h == int(expected):
                return True, f"foundation_height: {h}"
    return False, f"foundation_height: expected={expected} not matched"


def _check_protected_space(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "protected_space: false"
    ps = plan.get("protected_spaces") or (plan.get("plan_meta") or {}).get("protected_spaces")
    if isinstance(ps, list) and ps:
        return True, f"protected_space: count={len(ps)}"
    for c in _comps_of(plan):
        if (c.get("params") or {}).get("protected_spaces"):
            return True, "protected_space: component-scoped ok"
    return False, "protected_space: missing"


def _check_no_unauthorized_attachments(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "no_unauthorized_attachments: false"
    atts = _all_attachments(_comps_of(plan))
    return len(atts) == 0, f"no_unauthorized_attachments: count={len(atts)}"


def _check_forbid_ridge_decor(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "forbid_ridge_decor: false"
    for c in _comps_of(plan):
        p = c.get("params") or {}
        if p.get("roof_ridge_components") or p.get("roof_topology_components"):
            return False, "forbid_ridge_decor: ridge/topology components present"
    return True, "forbid_ridge_decor: ok"


def _check_min_towers(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    towers = [c for c in _comps_of(plan) if str(c.get("component_type", "")).upper() == "TOWER"]
    return len(towers) >= int(expected), f"min_towers: actual={len(towers)} required>={expected}"


def _check_multi_host(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "multi_host: false"
    masses = [c for c in _comps_of(plan) if str(c.get("component_type", "")).upper() in ("MASS_MAIN", "MASS_WING", "MASS_SECONDARY", "TOWER")]
    return len(masses) >= 2, f"multi_host: masses={len(masses)}"


def _check_multi_upper_host_penetration(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "multi_upper_host_penetration: false"
    for c in _comps_of(plan):
        uhs = (c.get("params") or {}).get("upper_host_ids")
        if isinstance(uhs, list) and len(uhs) >= 2:
            return True, f"multi_upper_host_penetration: count={len(uhs)}"
    return False, "multi_upper_host_penetration: requires upper_host_ids len>=2"


def _check_multi_elevation_terrace(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "multi_elevation_terrace: false"
    masses = [c for c in _comps_of(plan) if str(c.get("component_type", "")).upper().startswith("MASS")]
    tops = {int((c.get("relative_position") or {}).get("y") or 0) + int((c.get("dimensions") or {}).get("height") or 0) for c in masses}
    return len(tops) >= 2, f"multi_elevation_terrace: distinct_top_elevations={len(tops)}"


def _check_outer_and_inner_railing(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "outer_and_inner_railing: false"
    has_courtyard = any(str((c.get("params") or {}).get("plan_type", "")).lower() == "courtyard" for c in _comps_of(plan))
    has_rail = any(str(a.get("kind", "")).lower() == "terrace_railing" for a in _all_attachments(_comps_of(plan)))
    return (has_courtyard and has_rail), f"outer_and_inner_railing: courtyard={has_courtyard} railing={has_rail}"


def _check_open_courtyard(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "open_courtyard: false"
    ok = any(
        str(c.get("component_type", "")).upper() in ("COURTYARD", "COURTYARD_SPACE")
        or str((c.get("params") or {}).get("plan_type", "")).lower() in ("courtyard", "u_shape")
        for c in _comps_of(plan)
    )
    return ok, f"open_courtyard: {ok}"


def _check_require_walls(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "require_walls: false"
    ok = any(str(c.get("component_type", "")).upper() in ("WALL", "MASS_MAIN") for c in _comps_of(plan))
    return ok, f"require_walls: {ok}"


def _check_require_finial(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "require_finial: false"
    ok = any(
        str(a.get("kind", "")).lower() in ("ridge_terminal", "apex_finial", "finial")
        or str(a.get("role", "")).lower() in ("ridge_terminal", "finial")
        for a in _all_attachments(_comps_of(plan))
    )
    return ok, f"require_finial: {ok}"


def _check_domain(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    want = str(expected).strip().lower()
    if want == "under_eave":
        return _check_require_attachment_kind("under_eave_array", True, plan, geom)
    ok = any(str(a.get("domain", "")).lower() == want or want in str(a.get("kind", "")).lower() for a in _all_attachments(_comps_of(plan)))
    return ok, f"domain: expected={want} ok={ok}"


def _check_no_fallback(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "no_fallback: false"
    meta = plan.get("plan_meta") or {}
    fb = bool(meta.get("fallback_used") or meta.get("legacy_fallback"))
    return (not fb), f"no_fallback: fallback_used={fb}"


def _check_respect_allowed_facing(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "respect_allowed_facing: false"
    if geom is not None and geom.get("capability_gap"):
        code = str((geom["capability_gap"] or {}).get("code") or "")
        if code == "E_ROOF_COMPONENT_UNSUPPORTED":
            return False, "respect_allowed_facing: E_ROOF_COMPONENT_UNSUPPORTED"
    return True, "respect_allowed_facing: ok"


def _check_forbid_foreign_support(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "forbid_foreign_support: false"
    if geom is not None and geom.get("capability_gap"):
        code = str((geom["capability_gap"] or {}).get("code") or "")
        if code == "E_ROOF_COMPONENT_UNATTACHABLE":
            return False, "forbid_foreign_support: E_ROOF_COMPONENT_UNATTACHABLE"
    return True, "forbid_foreign_support: ok"


def _check_order_independent_colonnade_beam(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "order_independent_colonnade_beam: false"
    atts = _all_attachments(_comps_of(plan))
    has_col = any(str(a.get("kind", "")).lower() == "colonnade" for a in atts)
    has_beam = any(str(a.get("kind", "")).lower() == "beam_ring" for a in atts)
    return (has_col and has_beam), f"order_independent_colonnade_beam: colonnade={has_col} beam_ring={has_beam}"


def _check_independent_towers(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "independent_towers: false"
    towers = [c for c in _comps_of(plan) if str(c.get("component_type", "")).upper() in ("TOWER", "MASS_MAIN")]
    return len(towers) >= 2, f"independent_towers: count={len(towers)}"


def _check_max_repairs(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    used = int((plan.get("_eval_meta") or {}).get("repairs_used") or 0)
    return used <= int(expected), f"max_repairs: used={used} max={expected}"


def _check_repair_preserve_locked(expected: Any, plan: Dict[str, Any], geom: Optional[Dict[str, Any]]) -> Tuple[bool, str]:
    if not expected:
        return True, "repair_preserve_locked: false"
    mutated = bool((plan.get("_eval_meta") or {}).get("locked_mutated"))
    return (not mutated), f"repair_preserve_locked: mutated={mutated}"


HARD_CONSTRAINT_CHECKERS: Dict[str, Callable[[Any, Dict[str, Any], Optional[Dict[str, Any]]], Tuple[bool, str]]] = {
    "width": _check_width,
    "depth": _check_depth,
    "min_floors": _check_min_floors,
    "roof_type": _check_roof_type,
    "forbid_legacy_double_eave": _check_forbid_legacy_double_eave,
    "min_roof_tiers": _check_min_roof_tiers,
    "plan_type": _check_plan_type,
    "require_windows": _check_require_windows,
    "no_windows": _check_no_windows,
    "require_colonnade": lambda e, p, g: _check_require_attachment_kind("colonnade", e, p, g),
    "require_beam_ring": lambda e, p, g: _check_require_attachment_kind("beam_ring", e, p, g),
    "require_junction_molding": lambda e, p, g: _check_require_attachment_kind("junction_molding", e, p, g),
    "require_railing": lambda e, p, g: _check_require_attachment_kind("terrace_railing", e, p, g),
    "require_under_eave": lambda e, p, g: _check_require_attachment_kind("under_eave_array", e, p, g),
    "use_player_asset": _check_use_player_asset,
    "locked_wall_block": lambda e, p, g: _check_locked_block("wall_block", e, p, g),
    "locked_foundation_block": lambda e, p, g: _check_locked_block("foundation_block", e, p, g),
    "locked_stair_block": lambda e, p, g: _check_locked_block("stair_block", e, p, g),
    "forbid_wood": _check_forbid_wood,
    "penetrated_lower_roof": _check_penetrated_lower_roof,
    "csg_subtract": _check_csg_subtract,
    "require_stairs": _check_require_stairs,
    "composite_roof": _check_composite_roof,
    "roof_slope_profile": _check_roof_slope_profile,
    "roof_corner_lift": _check_roof_corner_lift,
    "target_sides": _check_target_sides,
    "open_sides": _check_open_sides,
    "require_foundation": _check_require_foundation,
    "foundation_height": _check_foundation_height,
    "protected_space": _check_protected_space,
    "no_unauthorized_attachments": _check_no_unauthorized_attachments,
    "forbid_ridge_decor": _check_forbid_ridge_decor,
    "min_towers": _check_min_towers,
    "multi_host": _check_multi_host,
    "multi_upper_host_penetration": _check_multi_upper_host_penetration,
    "multi_elevation_terrace": _check_multi_elevation_terrace,
    "outer_and_inner_railing": _check_outer_and_inner_railing,
    "open_courtyard": _check_open_courtyard,
    "require_walls": _check_require_walls,
    "require_finial": _check_require_finial,
    "domain": _check_domain,
    "no_fallback": _check_no_fallback,
    "respect_allowed_facing": _check_respect_allowed_facing,
    "forbid_foreign_support": _check_forbid_foreign_support,
    "order_independent_colonnade_beam": _check_order_independent_colonnade_beam,
    "independent_towers": _check_independent_towers,
    "max_repairs": _check_max_repairs,
    "repair_preserve_locked": _check_repair_preserve_locked,
}


def evaluate_hard_constraints(
    case: Dict[str, Any],
    plan: Dict[str, Any],
    java_geom: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    """Evaluates all hard constraints on a Canonical Building Plan + optional real Java geometry.

    NEVER passes an unimplemented constraint: any missing checker marks
    ``status = "NOT_EVALUATED"`` and ``hard_passed = False``.
    """
    failures: List[str] = []
    unimplemented: List[str] = []
    plan_assertions: List[Dict[str, Any]] = []
    geom_assertions: List[Dict[str, Any]] = []

    if not isinstance(plan, dict):
        return {
            "status": "FAILED",
            "hard_passed": False,
            "failures": ["plan_not_object"],
            "unimplemented": [],
            "plan_level_assertions": [],
            "final_geometry_assertions": [],
        }

    comps = _comps_of(plan)
    if not comps:
        return {
            "status": "FAILED",
            "hard_passed": False,
            "failures": ["empty_components"],
            "unimplemented": [],
            "plan_level_assertions": [],
            "final_geometry_assertions": [],
        }

    # Schema / roof_profile & capability catalog checks
    for idx, comp in enumerate(comps):
        params = comp.get("params") or {}
        if isinstance(params, dict):
            try:
                validate_roof_profile(params)
            except Exception as exc:
                failures.append(f"components[{idx}].params_invalid:{exc}")

    for cap_err in evaluate_capability(plan):
        failures.append(cap_err)

    # Final-geometry assertions when real Java compile result is present
    if java_geom is not None:
        compiled = bool(java_geom.get("compiled"))
        voxels = int(java_geom.get("voxel_count") or 0)
        geom_assertions.append({"check": "java_compiled", "passed": compiled, "detail": f"voxels={voxels}"})
        if not compiled:
            gap = java_geom.get("capability_gap") or {}
            failures.append(f"java_compile_failed:{gap.get('code', 'UNKNOWN')}")

    hc = case.get("hard_constraints") or {}
    for key, expected in hc.items():
        checker = HARD_CONSTRAINT_CHECKERS.get(key)
        if checker is None:
            unimplemented.append(key)
            plan_assertions.append({"constraint": key, "status": "NOT_EVALUATED", "passed": False})
            continue
        ok, detail = checker(expected, plan, java_geom)
        plan_assertions.append({"constraint": key, "status": "PASSED" if ok else "FAILED", "passed": ok, "detail": detail})
        if not ok:
            failures.append(f"{key}:{detail}")

    if unimplemented:
        status = "NOT_EVALUATED"
        hard_passed = False
    elif failures:
        status = "FAILED"
        hard_passed = False
    else:
        status = "PASSED"
        hard_passed = True

    return {
        "status": status,
        "hard_passed": hard_passed,
        "failures": failures,
        "unimplemented": unimplemented,
        "plan_level_assertions": plan_assertions,
        "final_geometry_assertions": geom_assertions,
    }


def score_architectural_quality(
    hard_passed: bool,
    *,
    hard_status: str = "PASSED",
    dimension_scores: Optional[Dict[str, float]] = None,
    dimension_basis: Optional[Dict[str, str]] = None,
    scoring_source: str = "NOT_EVALUATED",
) -> Dict[str, Any]:
    """Task 3: 100-point rubric; NEVER invents a fixed 80-point score.

    Returns NOT_EVALUATED when hard constraints fail, are incomplete, or no real
    scoring evidence (AUTOMATIC_GEOMETRY / HUMAN_REVIEW / VISION_REVIEW) is provided.
    """
    if scoring_source not in SCORING_SOURCES:
        raise ValueError(f"Unknown scoring_source: {scoring_source}")
    if not hard_passed or hard_status != "PASSED":
        return {
            "eligible": False,
            "total_score": None,
            "scoring_source": "NOT_EVALUATED",
            "dimensions": {k: None for k in QUALITY_WEIGHTS},
            "basis": {},
            "note": f"Hard constraint gate did not pass (status={hard_status}); soft quality score withheld.",
        }
    if scoring_source == "NOT_EVALUATED" or not dimension_scores:
        return {
            "eligible": False,
            "total_score": None,
            "scoring_source": "NOT_EVALUATED",
            "dimensions": {k: None for k in QUALITY_WEIGHTS},
            "basis": {},
            "note": "No real geometry/human/vision scoring evidence available.",
        }
    bounded: Dict[str, float] = {}
    total = 0.0
    for dim, weight in QUALITY_WEIGHTS.items():
        val = float(dimension_scores.get(dim, 0.0))
        clamped = max(0.0, min(float(weight), val))
        bounded[dim] = round(clamped, 2)
        total += clamped
    return {
        "eligible": True,
        "total_score": round(total, 2),
        "scoring_source": scoring_source,
        "dimensions": bounded,
        "basis": dict(dimension_basis or {}),
    }


def derive_automatic_geometry_scores(
    case: Dict[str, Any],
    plan: Dict[str, Any],
    java_geom: Optional[Dict[str, Any]],
    hard_result: Dict[str, Any],
) -> Dict[str, Any]:
    """Computes transparent evidence-backed AUTOMATIC_GEOMETRY scores ONLY from real Java compile output."""
    if not hard_result.get("hard_passed") or hard_result.get("status") != "PASSED":
        return score_architectural_quality(False, hard_status=str(hard_result.get("status", "FAILED")))
    if not java_geom or not java_geom.get("compiled"):
        return score_architectural_quality(True, hard_status="PASSED", scoring_source="NOT_EVALUATED")

    comps = _comps_of(plan)
    voxels = int(java_geom.get("voxel_count") or 0)
    bounds = java_geom.get("bounds") or {}
    blocks = java_geom.get("block_counts") or {}
    distinct_blocks = len(blocks)
    atts = _all_attachments(comps)

    dims = {
        "user_intent_fidelity": min(25.0, 25.0 if not hard_result.get("failures") else 0.0),
        "spatial_functional_rationality": min(20.0, 12.0 + (4.0 if java_geom.get("has_stairs") else 0.0) + (4.0 if voxels >= 100 else 0.0)),
        "massing_proportion_composition": min(15.0, 9.0 + min(6.0, len(comps) * 1.5)),
        "facade_roof_detail": min(15.0, 6.0 + (4.0 if java_geom.get("has_glass") else 0.0) + (5.0 if atts else 0.0)),
        "material_harmony": min(10.0, 5.0 + min(5.0, distinct_blocks * 1.0)),
        "component_composition_creativity": min(10.0, 4.0 + min(6.0, len(atts) * 2.0 + max(0, len(comps) - 1))),
        "generation_efficiency": 5.0 if int((plan.get("_eval_meta") or {}).get("repairs_used") or 0) == 0 else 3.0,
    }
    basis = {
        "user_intent_fidelity": f"all {len(hard_result.get('plan_level_assertions', []))} hard constraints passed",
        "spatial_functional_rationality": f"compiled voxels={voxels}, has_stairs={java_geom.get('has_stairs')}",
        "massing_proportion_composition": f"components={len(comps)}, bounds={bounds}",
        "facade_roof_detail": f"has_glass={java_geom.get('has_glass')}, attachments={len(atts)}",
        "material_harmony": f"distinct_final_blocks={distinct_blocks}",
        "component_composition_creativity": f"components={len(comps)}, attachments={len(atts)}",
        "generation_efficiency": f"repairs_used={int((plan.get('_eval_meta') or {}).get('repairs_used') or 0)}",
    }
    return score_architectural_quality(
        True,
        hard_status="PASSED",
        dimension_scores=dims,
        dimension_basis=basis,
        scoring_source="AUTOMATIC_GEOMETRY",
    )


def detect_live_api_credentials() -> Tuple[bool, str]:
    """Checks standard env vars without ever reading/printing secret values."""
    for var in ("OPENAI_API_KEY", "ANTHROPIC_API_KEY", "GEMINI_API_KEY", "FORMACRAFT_LLM_API_KEY", "DEEPSEEK_API_KEY"):
        if os.environ.get(var):
            return True, var
    return False, ""


def compile_plan_with_java_bridge(plan: Dict[str, Any], timeout_sec: int = 120) -> Dict[str, Any]:
    """Invokes the real Java headless compiler bridge (HeadlessPlanCompileCli) via Gradle."""
    with tempfile.TemporaryDirectory(prefix="fc_e11_compile_") as td:
        plan_file = Path(td) / "plan.json"
        out_file = Path(td) / "result.json"
        clean_plan = {k: v for k, v in plan.items() if not str(k).startswith("_")}
        plan_file.write_text(json.dumps(clean_plan, ensure_ascii=False), encoding="utf-8")
        gradlew = "gradlew.bat" if os.name == "nt" else "./gradlew"
        cmd = [
            str(ROOT / gradlew),
            "--quiet",
            "compilePlanHeadless",
            f"-PplanFile={plan_file}",
            f"-PoutFile={out_file}",
        ]
        proc = subprocess.run(cmd, cwd=str(ROOT), capture_output=True, text=True, timeout=timeout_sec)
        if proc.returncode != 0 or not out_file.is_file():
            return {
                "compiled": False,
                "voxel_count": 0,
                "capability_gap": {
                    "code": "E_JAVA_BRIDGE_FAILED",
                    "message": (proc.stderr or proc.stdout or "headless compile failed")[:400],
                    "path": "java_bridge",
                },
            }
        return json.loads(out_file.read_text(encoding="utf-8"))


def _default_live_provider(system_prompt: str, user_prompt: str, case: Dict[str, Any]) -> Dict[str, Any]:
    """Real OpenAI-compatible provider call reusing app.services.llm_client."""
    from app.services.llm_client import create_openai_client, resolve_llm_config
    cfg = resolve_llm_config(None)
    client = create_openai_client(cfg)
    if client is None:
        raise RuntimeError("Configured LLM client unavailable")
    resp = client.chat.completions.create(
        model=cfg.model,
        messages=[
            {"role": "system", "content": system_prompt},
            {"role": "user", "content": user_prompt},
        ],
        response_format={"type": "json_object"},
        temperature=0.2,
    )
    content = resp.choices[0].message.content or ""
    usage = getattr(resp, "usage", None)
    tok = None
    if usage is not None:
        tok = {
            "prompt_tokens": int(getattr(usage, "prompt_tokens", 0) or 0),
            "completion_tokens": int(getattr(usage, "completion_tokens", 0) or 0),
            "total_tokens": int(getattr(usage, "total_tokens", 0) or 0),
        }
    return {
        "raw_response": content,
        "model": cfg.model,
        "token_usage": tok,
    }


def _parse_and_normalize_response(raw_response: str, user_prompt: str) -> Tuple[Optional[Dict[str, Any]], Optional[str], Optional[str]]:
    """Parses raw LLM JSON response and runs the real production _normalize_llm_plan_output."""
    try:
        parsed = json.loads(raw_response)
    except Exception as exc:
        return None, "json_parse", f"invalid_json:{exc}"
    if not isinstance(parsed, dict):
        return None, "json_parse", "root_not_object"
    req = BuildRequest(
        player={"name": "eval", "pos": {"x": 0, "y": 64, "z": 0}, "facing": "north"},
        world={"dimension": "minecraft:overworld", "biome": "minecraft:plains"},
        requestText=user_prompt,
    )
    try:
        normalized = _normalize_llm_plan_output(parsed, req)
    except Exception as exc:
        return None, "normalizer", f"normalizer_exception:{exc}"
    return normalized, None, None


def run_evaluation(
    dataset: Dict[str, Any],
    *,
    mode: str,
    max_requests: int = 12,
    max_cost_usd: float = 2.0,
    provider_fn: Optional[ProviderFn] = None,
    java_compiler_fn: Optional[JavaCompilerFn] = None,
    replay_file: Optional[Path] = None,
) -> Dict[str, Any]:
    """Unified honest evaluation runner supporting LIVE_ONLINE, OFFLINE_REPLAY, and SYNTHETIC_HARNESS_TEST."""
    system_prompt = build_llm_plan_system_prompt()
    prompt_hash = hashlib.sha256(system_prompt.encode("utf-8")).hexdigest()[:16]
    cap_path = ROOT / "src/main/resources/assets/formacraft/generation_capability_catalog.json"
    cap_hash = hashlib.sha256(cap_path.read_bytes()).hexdigest()[:16] if cap_path.exists() else "missing"
    arch_caps = architectural_capabilities()

    selected = select_cases(dataset, mode, max_requests)
    planned_count = len(selected)

    if mode in ("smoke", "full"):
        if provider_fn is None:
            has_key, _ = detect_live_api_credentials()
            if not has_key:
                return {
                    "schema": "formacraft.e1_eval_report.v2",
                    "execution_mode": "NOT_EXECUTED",
                    "requested_mode": mode,
                    "live_online_executed": False,
                    "reason": "No live LLM API credentials detected; refusing to degrade to offline/synthetic replay.",
                    "dataset_total_cases": len(dataset["cases"]),
                    "planned_cases": planned_count,
                    "executed_cases": 0,
                    "provider_calls": 0,
                    "max_requests": max_requests,
                    "max_cost_usd": max_cost_usd,
                    "prompt_version_sha": prompt_hash,
                    "capability_catalog_sha": cap_hash,
                    "architectural_capabilities_count": len(arch_caps),
                    "records": [],
                }
            active_provider = _default_live_provider
        else:
            active_provider = provider_fn
        exec_mode = "LIVE_ONLINE"
    elif mode == "offline-replay":
        rpath = replay_file or DEFAULT_REPLAY_PATH
        if not rpath.is_file():
            return {
                "schema": "formacraft.e1_eval_report.v2",
                "execution_mode": "NOT_EXECUTED",
                "requested_mode": mode,
                "live_online_executed": False,
                "reason": f"Saved model responses file not found: {rpath}",
                "dataset_total_cases": len(dataset["cases"]),
                "planned_cases": planned_count,
                "executed_cases": 0,
                "provider_calls": 0,
                "prompt_version_sha": prompt_hash,
                "capability_catalog_sha": cap_hash,
                "records": [],
            }
        saved_map = json.loads(rpath.read_text(encoding="utf-8")).get("responses", {})
        selected = [c for c in dataset["cases"] if c["id"] in saved_map][:max(0, int(max_requests))]
        planned_count = len(selected)

        def _replay_provider(sp: str, up: str, c: Dict[str, Any]) -> Dict[str, Any]:
            entry = saved_map[c["id"]]
            raw = entry["raw_response"] if isinstance(entry.get("raw_response"), str) else json.dumps(entry["raw_response"], ensure_ascii=False)
            return {
                "raw_response": raw,
                "model": entry.get("model", "saved-replay"),
                "token_usage": entry.get("token_usage"),
                "snapshot_fingerprint": entry.get("snapshot_fingerprint", ""),
            }

        active_provider = _replay_provider
        exec_mode = "OFFLINE_REPLAY"
    else:
        # Explicit SYNTHETIC_HARNESS_TEST mode — never masquerades as OFFLINE_REPLAY or LIVE_ONLINE
        def _synthetic_provider(sp: str, up: str, c: Dict[str, Any]) -> Dict[str, Any]:
            synthetic_plan = {
                "mode": "build",
                "style_profile": "medieval_classic",
                "anchor": {"x": 0, "y": 0, "z": 0},
                "components": [{
                    "component_type": "MASS_MAIN",
                    "slot_id": "main",
                    "relative_position": {"x": 0, "y": 0, "z": 0},
                    "dimensions": {"width": 15, "depth": 11, "height": 5},
                    "features": [],
                    "params": {"component_id": "m0", "wall_block": "minecraft:stone_bricks", "roof_type": "none"},
                }],
            }
            return {"raw_response": json.dumps(synthetic_plan), "model": "synthetic-harness", "token_usage": None}

        active_provider = _synthetic_provider
        exec_mode = "SYNTHETIC_HARNESS_TEST"

    records: List[Dict[str, Any]] = []
    provider_calls = 0
    accumulated_cost = 0.0
    budget_stopped = False

    for c in selected:
        if exec_mode == "LIVE_ONLINE" and accumulated_cost >= max_cost_usd:
            budget_stopped = True
            break
        t0 = time.perf_counter()
        raw_resp = ""
        model_name = ""
        token_usage = None
        snap_fp = ""
        normalized_plan = None
        java_geom = None
        cap_gap = None
        fail_cat = None

        try:
            prov_out = active_provider(system_prompt, c["prompt"], c)
            provider_calls += 1
            raw_resp = str(prov_out.get("raw_response") or "")
            model_name = str(prov_out.get("model") or "unknown")
            token_usage = prov_out.get("token_usage")
            snap_fp = str(prov_out.get("snapshot_fingerprint") or "")
        except Exception as exc:
            elapsed_ms = round((time.perf_counter() - t0) * 1000.0, 2)
            records.append({
                "case_id": c["id"],
                "level": c["level"],
                "category": c["category"],
                "execution_mode": exec_mode,
                "prompt": c["prompt"],
                "model": model_name or "unknown",
                "prompt_version_sha": prompt_hash,
                "capability_catalog_sha": cap_hash,
                "snapshot_fingerprint": snap_fp,
                "raw_response": "",
                "normalized_plan": None,
                "java_compile_result": None,
                "capability_gap": None,
                "hard_passed": False,
                "hard_status": "FAILED",
                "hard_errors": [f"provider_error:{exc}"],
                "failure_category": "I",
                "quality": score_architectural_quality(False, hard_status="FAILED"),
                "latency_ms": elapsed_ms,
                "token_usage": None,
                "cost_usd": None,
                "cost_status": "PROVIDER_ERROR",
            })
            continue

        cost_usd, cost_status = estimate_cost_usd(model_name, token_usage)
        if cost_usd is not None:
            accumulated_cost += cost_usd

        normalized_plan, parse_stage, parse_err = _parse_and_normalize_response(raw_resp, c["prompt"])
        if parse_err is not None or normalized_plan is None:
            elapsed_ms = round((time.perf_counter() - t0) * 1000.0, 2)
            records.append({
                "case_id": c["id"],
                "level": c["level"],
                "category": c["category"],
                "execution_mode": exec_mode,
                "prompt": c["prompt"],
                "model": model_name,
                "prompt_version_sha": prompt_hash,
                "capability_catalog_sha": cap_hash,
                "snapshot_fingerprint": snap_fp,
                "raw_response": raw_resp,
                "normalized_plan": None,
                "java_compile_result": None,
                "capability_gap": None,
                "hard_passed": False,
                "hard_status": "FAILED",
                "hard_errors": [parse_err or "parse_failed"],
                "failure_category": classify_failure("", parse_stage or "json_parse"),
                "quality": score_architectural_quality(False, hard_status="FAILED"),
                "latency_ms": elapsed_ms,
                "token_usage": token_usage,
                "cost_usd": cost_usd,
                "cost_status": cost_status,
            })
            continue

        if java_compiler_fn is not None:
            java_geom = java_compiler_fn(normalized_plan)
            cap_gap = java_geom.get("capability_gap") if isinstance(java_geom, dict) else None
            if isinstance(java_geom, dict) and java_geom.get("snapshot_fingerprint"):
                snap_fp = str(java_geom["snapshot_fingerprint"])

        hard_res = evaluate_hard_constraints(c, normalized_plan, java_geom)
        hard_ok = bool(hard_res["hard_passed"])
        if not hard_ok:
            if cap_gap and isinstance(cap_gap, dict):
                fail_cat = classify_failure(str(cap_gap.get("code") or ""), "java", hard_passed=False)
            else:
                fail_cat = classify_failure("E_HARD_CONSTRAINT", "llm_intent", hard_passed=False)

        quality = derive_automatic_geometry_scores(c, normalized_plan, java_geom, hard_res)
        elapsed_ms = round((time.perf_counter() - t0) * 1000.0, 2)
        records.append({
            "case_id": c["id"],
            "level": c["level"],
            "category": c["category"],
            "execution_mode": exec_mode,
            "prompt": c["prompt"],
            "model": model_name,
            "prompt_version_sha": prompt_hash,
            "capability_catalog_sha": cap_hash,
            "snapshot_fingerprint": snap_fp,
            "raw_response": raw_resp,
            "normalized_plan": normalized_plan,
            "java_compile_result": java_geom,
            "capability_gap": cap_gap,
            "hard_passed": hard_ok,
            "hard_status": hard_res["status"],
            "hard_errors": hard_res["failures"],
            "unimplemented_constraints": hard_res["unimplemented"],
            "hard_constraints_detail": {
                "plan_level": hard_res["plan_level_assertions"],
                "final_geometry": hard_res["final_geometry_assertions"],
            },
            "failure_category": fail_cat,
            "quality": quality,
            "latency_ms": elapsed_ms,
            "token_usage": token_usage,
            "cost_usd": cost_usd,
            "cost_status": cost_status,
        })

    return {
        "schema": "formacraft.e1_eval_report.v2",
        "execution_mode": exec_mode,
        "requested_mode": mode,
        "live_online_executed": exec_mode == "LIVE_ONLINE" and provider_fn is None and provider_calls > 0,
        "dataset_total_cases": len(dataset["cases"]),
        "planned_cases": planned_count,
        "executed_cases": len(records),
        "provider_calls": provider_calls,
        "accumulated_cost_usd": round(accumulated_cost, 6),
        "budget_stopped": budget_stopped,
        "prompt_version_sha": prompt_hash,
        "capability_catalog_sha": cap_hash,
        "architectural_capabilities_count": len(arch_caps),
        "records": records,
    }


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="FormaCraft Phase E.1.1 LLM Architectural Evaluation Harness")
    parser.add_argument("--mode", choices=("offline-replay", "smoke", "full", "synthetic-test"), default="offline-replay")
    parser.add_argument("--max-requests", type=int, default=12)
    parser.add_argument("--max-cost-usd", type=float, default=2.0)
    parser.add_argument("--replay-file", type=str, default="")
    parser.add_argument("--java-compile", action="store_true", help="Compile normalized plans through headless Java ComponentPlanCompiler.")
    parser.add_argument("--out", type=str, default="")
    args = parser.parse_args(argv)

    dataset = load_dataset()
    java_fn = compile_plan_with_java_bridge if args.java_compile else None
    rpath = Path(args.replay_file) if args.replay_file else DEFAULT_REPLAY_PATH

    report = run_evaluation(
        dataset,
        mode=args.mode,
        max_requests=args.max_requests,
        max_cost_usd=args.max_cost_usd,
        java_compiler_fn=java_fn,
        replay_file=rpath,
    )
    text = json.dumps(report, indent=2, ensure_ascii=False)
    if args.out:
        out_p = Path(args.out)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_text(text + "\n", encoding="utf-8")
    print(text)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
