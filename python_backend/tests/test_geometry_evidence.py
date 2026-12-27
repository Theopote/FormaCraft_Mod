"""Offline plan evidence must not claim an unobserved final building."""
import json
from pathlib import Path

from eval.golden_eval import evaluate_plan, promote_scenario_hard_checks


def fixture(name):
    path = Path(__file__).parents[1] / "eval" / "fixtures" / "plans" / (name + "_golden.json")
    return json.loads(path.read_text(encoding="utf-8"))


def test_bridge_needs_deck_evidence_not_residential_tokens():
    result = evaluate_plan(fixture("golden_gate_bridge"))
    assert result.pending_geometry == ["deck_connectivity"]
    assert {"has_windows", "has_roof", "has_entrance"} <= set(result.not_applicable)
    assert not set(result.not_applicable).intersection(c.name for c in result.checks)
    promote_scenario_hard_checks(result, {"hard_checks": ["deck_connectivity"]})
    assert "deck_connectivity" in {c.name for c in result.hard_failures}


def test_hall_has_no_window_evidence_until_expanded():
    result = evaluate_plan(fixture("foguang_temple_hall"))
    assert "has_windows" in result.pending_geometry
    assert "has_windows" not in {c.name for c in result.checks}
    promote_scenario_hard_checks(result, {"hard_checks": ["has_windows"]})
    assert not result.ok


def test_two_court_layout_still_checked():
    plan = fixture("mingqing_courtyard")
    court = plan["components"][0]
    court["dimensions"].update(width=56, depth=96)
    court["params"].update(width=56, depth=96, courtyardCount=2, includeScreenWall=True)
    result = evaluate_plan(plan)
    assert "has_entrance" in result.pending_geometry
    assert any(c.name == "courtyard_layout_fit" and c.passed for c in result.checks)


def test_explicit_components_still_report_missing_entrance():
    plan = fixture("cottage_refined")
    plan["components"] = [c for c in plan["components"] if c["component_type"] != "ENTRANCE"]
    result = evaluate_plan(plan)
    assert "has_entrance" in {c.name for c in result.soft_failures}
    assert not result.pending_geometry
