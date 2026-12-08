"""Phase 02.4.3-E.1 & E.1.1 Evaluation Harness Tests (EF01-EF06, EF16)."""
from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "python_backend"))

from app.services.generation_capability import (
    architectural_capabilities,
    architectural_capability_status,
)
from app.services.llm_plan_system_prompt import build_llm_plan_system_prompt
from eval.e1_live_llm_eval import (
    DEFAULT_REPLAY_PATH,
    FAILURE_CATEGORIES,
    HARD_CONSTRAINT_CHECKERS,
    QUALITY_WEIGHTS,
    classify_failure,
    estimate_cost_usd,
    evaluate_hard_constraints,
    load_dataset,
    run_evaluation,
    score_architectural_quality,
    select_cases,
)


def test_dataset_has_48_natural_language_cases_and_100_percent_constraint_coverage():
    ds = load_dataset()
    cases = ds["cases"]
    assert len(cases) == 48
    by_level = {"L1": 0, "L2": 0, "L3": 0, "L4": 0}
    smoke_count = 0
    all_keys = set()
    for c in cases:
        by_level[c["level"]] += 1
        if c.get("smoke"):
            smoke_count += 1
        assert "{" not in c["prompt"] and "}" not in c["prompt"]
        all_keys.update((c.get("hard_constraints") or {}).keys())
    assert by_level == {"L1": 12, "L2": 12, "L3": 12, "L4": 12}
    assert smoke_count == 12
    # EF03: Every single hard_constraint key in the 48-case dataset has an implemented checker
    missing = all_keys - set(HARD_CONSTRAINT_CHECKERS.keys())
    assert not missing, f"Unimplemented dataset hard_constraints: {sorted(missing)}"


def test_ef01_smoke_invokes_real_provider_and_missing_creds_never_degrades(monkeypatch):
    ds = load_dataset()
    for v in ("OPENAI_API_KEY", "ANTHROPIC_API_KEY", "GEMINI_API_KEY", "FORMACRAFT_LLM_API_KEY", "DEEPSEEK_API_KEY"):
        monkeypatch.delenv(v, raising=False)

    # Without credentials or injected provider, smoke MUST return NOT_EXECUTED (never OFFLINE_REPLAY)
    no_cred = run_evaluation(ds, mode="smoke", max_requests=12)
    assert no_cred["execution_mode"] == "NOT_EXECUTED"
    assert no_cred["live_online_executed"] is False
    assert no_cred["provider_calls"] == 0
    assert no_cred["planned_cases"] == 12
    assert no_cred["executed_cases"] == 0

    # With controllable test provider, smoke genuinely invokes the provider on all 12 smoke cases
    calls = []

    def fake_provider(sys_prompt: str, user_prompt: str, case: dict) -> dict:
        calls.append(case["id"])
        return {
            "raw_response": json.dumps({
                "mode": "build",
                "style_profile": "modern_minimalist",
                "anchor": {"x": 0, "y": 0, "z": 0},
                "components": [{
                    "component_type": "MASS_MAIN",
                    "slot_id": "main",
                    "relative_position": {"x": 0, "y": 0, "z": 0},
                    "dimensions": {"width": 15, "depth": 11, "height": 8},
                    "features": [],
                    "params": {"component_id": "m0", "wall_block": "minecraft:white_concrete", "roof_type": "flat", "floor_count": 2},
                }],
            }),
            "model": "gpt-4o-mini",
            "token_usage": {"prompt_tokens": 500, "completion_tokens": 200},
        }

    res = run_evaluation(ds, mode="smoke", max_requests=12, provider_fn=fake_provider)
    assert res["execution_mode"] == "LIVE_ONLINE"
    assert res["provider_calls"] == 12
    assert res["executed_cases"] == 12
    assert len(calls) == 12


def test_ef02_full_vs_smoke_selection_and_budget_and_unknown_pricing():
    ds = load_dataset()
    assert len(select_cases(ds, "smoke", 100)) == 12
    assert len(select_cases(ds, "full", 100)) == 48
    assert len(select_cases(ds, "full", 20)) == 20

    # Unknown model price must NOT fabricate USD cost
    cost, status = estimate_cost_usd("my-custom-unknown-llm", {"prompt_tokens": 1000, "completion_tokens": 500})
    assert cost is None
    assert status == "UNKNOWN_MODEL_PRICE"

    # Known model price computes positive cost and respects max_cost_usd budget stop
    calls = 0

    def pricey_provider(sp, up, c):
        nonlocal calls
        calls += 1
        return {
            "raw_response": json.dumps({"mode": "build", "components": [{"component_type": "MASS_MAIN", "dimensions": {"width": 10, "depth": 10, "height": 5}, "params": {"component_id": "m0"}}]}),
            "model": "gpt-4o",
            "token_usage": {"prompt_tokens": 100_000, "completion_tokens": 50_000},
        }

    budget_res = run_evaluation(ds, mode="full", max_requests=10, max_cost_usd=0.50, provider_fn=pricey_provider)
    assert budget_res["budget_stopped"] is True
    assert budget_res["provider_calls"] < 10


def test_ef03_unimplemented_hard_constraint_returns_not_evaluated():
    fake_case = {"id": "X_01", "hard_constraints": {"future_unimplemented_rule": True}}
    plan = {"mode": "build", "components": [{"component_type": "MASS_MAIN", "dimensions": {"width": 10, "depth": 10, "height": 5}, "params": {"component_id": "m0"}}]}
    res = evaluate_hard_constraints(fake_case, plan)
    assert res["status"] == "NOT_EVALUATED"
    assert res["hard_passed"] is False
    assert "future_unimplemented_rule" in res["unimplemented"]


def test_ef04_counterexamples_reject_mismatched_dimensions_materials_and_components():
    ds = load_dataset()
    by_id = {c["id"]: c for c in ds["cases"]}
    wrong_15x11 = {
        "mode": "build",
        "components": [{
            "component_type": "MASS_MAIN",
            "dimensions": {"width": 15, "depth": 11, "height": 5},
            "params": {"component_id": "m0", "wall_block": "minecraft:stone_bricks", "roof_type": "none"},
        }],
    }
    # L4_01 demands 13x9 -> 15x11 MUST FAIL
    r_l401 = evaluate_hard_constraints(by_id["L4_01"], wrong_15x11)
    assert r_l401["hard_passed"] is False
    assert any("width" in f for f in r_l401["failures"])

    # L1_09 demands player asset -> no asset MUST FAIL
    r_l109 = evaluate_hard_constraints(by_id["L1_09"], wrong_15x11)
    assert r_l109["hard_passed"] is False
    assert any("use_player_asset" in f for f in r_l109["failures"])

    # L4_03 demands 2 roof tiers + polished_andesite -> single stone_bricks mass MUST FAIL
    r_l403 = evaluate_hard_constraints(by_id["L4_03"], wrong_15x11)
    assert r_l403["hard_passed"] is False
    assert any("locked_wall_block" in f for f in r_l403["failures"])

    # L2_05 demands l_shape + railing + windows -> plain rect MUST FAIL
    r_l205 = evaluate_hard_constraints(by_id["L2_05"], wrong_15x11)
    assert r_l205["hard_passed"] is False
    assert any("plan_type" in f for f in r_l205["failures"])


def test_ef05_no_hardcoded_80_score_without_evidence():
    assert sum(QUALITY_WEIGHTS.values()) == 100
    q_missing = score_architectural_quality(True, hard_status="PASSED", scoring_source="NOT_EVALUATED")
    assert q_missing["eligible"] is False
    assert q_missing["total_score"] is None
    assert q_missing["scoring_source"] == "NOT_EVALUATED"

    q_fail = score_architectural_quality(False, hard_status="FAILED", dimension_scores={"user_intent_fidelity": 25}, scoring_source="AUTOMATIC_GEOMETRY")
    assert q_fail["eligible"] is False
    assert q_fail["total_score"] is None


def test_ef06_and_ef16_saved_response_offline_replay_and_runtime_capabilities():
    # Task 8.4: runtime architectural_capabilities wired into generation_capability + system prompt
    caps = architectural_capabilities()
    assert len(caps) >= 8
    assert architectural_capability_status("legacy_double_eave") == "UNSUPPORTED"
    assert architectural_capability_status("multi_tier_roof") == "SUPPORTED"
    prompt = build_llm_plan_system_prompt()
    assert "RUNTIME ARCHITECTURAL CAPABILITIES" in prompt
    assert "legacy_double_eave: UNSUPPORTED" in prompt

    # EF16: OFFLINE_REPLAY consumes real saved responses (not uniform 15x11 stub)
    ds = load_dataset()
    assert DEFAULT_REPLAY_PATH.is_file()

    def fake_java_compile(plan: dict) -> dict:
        comps = plan.get("components") or []
        has_glass = any(c.get("component_type") == "FACADE_WINDOWS" for c in comps)
        blocks = {}
        for c in comps:
            wb = (c.get("params") or {}).get("wall_block")
            if wb:
                blocks[wb] = 120
        return {
            "compiled": True,
            "voxel_count": 480,
            "bounds": {"width": 15, "depth": 11, "height": 8},
            "has_glass": has_glass,
            "has_stairs": False,
            "has_railing": False,
            "has_wood": False,
            "block_counts": blocks,
            "snapshot_fingerprint": "snap_ef16_test",
            "capability_gap": None,
        }

    rep = run_evaluation(ds, mode="offline-replay", max_requests=12, java_compiler_fn=fake_java_compile)
    assert rep["execution_mode"] == "OFFLINE_REPLAY"
    assert rep["live_online_executed"] is False
    assert rep["executed_cases"] == 3
    by_case = {r["case_id"]: r for r in rep["records"]}
    assert by_case["L1_01"]["hard_passed"] is True
    assert by_case["L4_01"]["hard_passed"] is True
    assert by_case["L4_03"]["hard_passed"] is True
    assert by_case["L1_01"]["quality"]["scoring_source"] == "AUTOMATIC_GEOMETRY"
    assert by_case["L1_01"]["quality"]["basis"]
    assert by_case["L1_01"]["snapshot_fingerprint"] == "snap_ef16_test"

    # Without java_compiler_fn, quality MUST be NOT_EVALUATED (never hardcoded 80)
    rep_no_java = run_evaluation(ds, mode="offline-replay", max_requests=12, java_compiler_fn=None)
    for rec in rep_no_java["records"]:
        assert rec["quality"]["scoring_source"] == "NOT_EVALUATED"
        assert rec["quality"]["total_score"] is None

    assert len(FAILURE_CATEGORIES) == 9
    assert classify_failure("UNSUPPORTED_DOUBLE_EAVE", "java") == "D"
    assert classify_failure("E_ROOF_TIER_INVALID", "java") == "E"
    assert classify_failure("TIMEOUT", "api") == "I"
