"""Unit tests for Phase 02.4.3-E.1 48-case evaluation dataset & live/offline harness."""
from __future__ import annotations

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "python_backend"))

from eval.e1_live_llm_eval import (
    FAILURE_CATEGORIES,
    QUALITY_WEIGHTS,
    classify_failure,
    evaluate_hard_constraints,
    load_dataset,
    run_offline_replay,
    score_architectural_quality,
    select_cases,
)


def test_e1_dataset_has_48_cases_and_12_smoke():
    ds = load_dataset()
    cases = ds["cases"]
    assert len(cases) == 48
    by_level = {}
    for c in cases:
        by_level[c["level"]] = by_level.get(c["level"], 0) + 1
        assert isinstance(c["prompt"], str) and len(c["prompt"]) >= 12
        assert "{" not in c["prompt"], "Prompts must be natural language, never raw JSON"
    assert by_level == {"L1": 12, "L2": 12, "L3": 12, "L4": 12}
    smoke = select_cases(ds, "smoke", 48)
    assert len(smoke) == 12


def test_quality_rubric_requires_hard_pass_and_sums_to_100():
    assert sum(QUALITY_WEIGHTS.values()) == 100
    blocked = score_architectural_quality(False, {k: float(w) for k, w in QUALITY_WEIGHTS.items()})
    assert blocked["eligible"] is False
    assert blocked["total_score"] == 0.0

    passed = score_architectural_quality(True, {k: float(w) for k, w in QUALITY_WEIGHTS.items()}, "HUMAN_REVIEW")
    assert passed["eligible"] is True
    assert passed["total_score"] == 100.0
    assert passed["scoring_source"] == "HUMAN_REVIEW"


def test_failure_taxonomy_covers_a_through_i():
    assert sorted(FAILURE_CATEGORIES.keys()) == ["A", "B", "C", "D", "E", "F", "G", "H", "I"]
    assert classify_failure("", "api") == "I"
    assert classify_failure("", "schema") == "C"
    assert classify_failure("E_ROOF_COMPONENT_UNSUPPORTED", "compile") == "F"
    assert classify_failure("UNSUPPORTED_DOUBLE_EAVE", "compile") == "D"
    assert classify_failure("E_ROOF_TIER_INVALID", "compile") == "E"
    assert classify_failure("", "repair") == "G"
    assert classify_failure("", "quality", hard_passed=True) == "H"


def test_hard_constraints_reject_legacy_double_eave_and_bad_inter_tier():
    case = {"hard_constraints": {"forbid_legacy_double_eave": True, "min_roof_tiers": 2}}
    bad_plan = {
        "components": [
            {"component_type": "ROOF", "params": {"roof_type": "double_eave"}},
        ]
    }
    ok, errs = evaluate_hard_constraints(case, bad_plan)
    assert not ok
    assert "forbidden_legacy_double_eave_used" in errs
    assert any(e.startswith("min_roof_tiers_unmet:") for e in errs)


def test_offline_replay_is_honestly_labeled_and_traceable():
    ds = load_dataset()
    rep = run_offline_replay(ds, 12)
    assert rep["execution_mode"] == "OFFLINE_REPLAY"
    assert rep["live_online_executed"] is False
    assert rep["evaluated_cases"] == 12
    assert len(rep["prompt_version_sha"]) == 16
    for rec in rep["records"]:
        assert rec["execution_mode"] == "OFFLINE_REPLAY"
        assert "quality" in rec
