import copy
import math
import pytest
from app.models.roof_profile import validate_roof_profile, profile_json_properties
from app.models.llm_plan import ComponentModel
from app.models.llm_plan_json_schema import build_llm_plan_json_schema
from app.services.llm_plan_normalization import _normalize_llm_plan_output

KNOTS = [[0, 0], [.25, .1], [.5, .3], [.75, .62], [1, 1]]


@pytest.mark.parametrize("mode,extra", [("linear", {}), ("power", {"roof_profile_exponent": 2.4}),
                                      ("piecewise_linear", {"roof_profile_knots": KNOTS})])
def test_profile_model_and_normalization_preserve_design(mode, extra):
    params = {"component_id": "roof", "host_id": "body", "roof_type": "hip", "roof_height": 10,
              "roof_slope_profile": mode, **copy.deepcopy(extra)}
    raw = copy.deepcopy(params)
    component = {"component_type": "ROOF", "relative_position": {"x": 0, "y": 4, "z": 0},
                 "dimensions": {"width": 21, "depth": 15, "height": 10}, "params": params}
    assert ComponentModel.model_validate(component).params == raw
    plan = {"mode": "build", "style_profile": "unknown_blended_culture", "components": [component]}
    normalized = _normalize_llm_plan_output(copy.deepcopy(plan), req=None, building_profile=None)
    result = next(c for c in normalized["components"] if c["component_type"] == "ROOF")["params"]
    for key, value in raw.items():
        assert result[key] == value
    for key in ("roof_slope_profile", *extra):
        assert result["design_sources"][key] == "AI_PLANNED"
    assert params == raw


@pytest.mark.parametrize("value", [None, 0, -1, 33, math.nan, math.inf, "2", True])
def test_invalid_exponents_are_not_coerced(value):
    with pytest.raises(ValueError, match="roof_profile_exponent"):
        validate_roof_profile({"roof_slope_profile": "power", "roof_profile_exponent": value})


@pytest.mark.parametrize("points", [None, [], [[0, 0]], [[0, 0], [1, .8]], [[.1, 0], [1, 1]],
    [[0, 0], [.5, .5], [.5, .6], [1, 1]], [[0, 0], [.7, .5], [.6, .8], [1, 1]],
    [[0, 0], [.4, .6], [.7, .5], [1, 1]], [[0, 0], [.5, math.nan], [1, 1]],
    [[0, 0], [.5, math.inf], [1, 1]], [[0, 0], [None, .5], [1, 1]], [[0, 0], [True, .5], [1, 1]],
    [[i / 64, i / 64] for i in range(65)]])
def test_invalid_knots_fail_without_repair(points):
    raw = copy.deepcopy(points)
    with pytest.raises(ValueError, match="roof_profile_knots"):
        validate_roof_profile({"roof_slope_profile": "piecewise_linear", "roof_profile_knots": points})
    assert repr(points) == repr(raw)


def test_schema_and_alias_priority_match_execution_contract():
    fields = profile_json_properties()
    params = build_llm_plan_json_schema(strict=False)["properties"]["components"]["items"]["properties"]["params"]
    assert params["properties"] == fields and params["additionalProperties"] is True
    validate_roof_profile({"roof_slope_profile": "power", "roof_profile_exponent": 2,
                          "roofProfileExponent": "invalid_lower_default", "design_sources": {
                              "roof_profile_exponent": "USER_EXPLICIT", "roofProfileExponent": "TECHNICAL_DEFAULT"}})
    with pytest.raises(ValueError, match="conflicting aliases"):
        validate_roof_profile({"roof_slope_profile": "power", "roof_profile_exponent": 2, "roofProfileExponent": 3})


def test_zero_slope_segments_are_design_and_not_smoothed():
    points = [[0, 0], [.25, 0], [.5, .5], [.75, .5], [1, 1]]
    validate_roof_profile({"roof_slope_profile": "piecewise_linear", "roof_profile_knots": points})
    assert points[1][1] == 0 and points[2][1] == points[3][1]


def test_shared_parity_fixtures_match_java_contract():
    import json
    from pathlib import Path
    fixture_path = Path(__file__).resolve().parents[2] / "src/test/resources/fixtures/roof_profile_parity_fixtures.json"
    cases = json.loads(fixture_path.read_text(encoding="utf-8"))
    assert len(cases) >= 15
    for case in cases:
        params = copy.deepcopy(case["params"])
        if case["accept"]:
            validate_roof_profile(params)
        else:
            with pytest.raises(ValueError, match=case["errorField"]):
                validate_roof_profile(params)


def test_default_response_format_strategy_preserves_open_roof_params(monkeypatch):
    import json
    from types import SimpleNamespace
    from app.models.llm_plan_json_schema import (
        call_chat_with_llm_plan_response_formats,
        iter_llm_plan_response_formats,
        resolve_llmplan_json_schema_strict,
        schema_supports_open_component_params,
    )

    monkeypatch.delenv("LLMPLAN_JSON_SCHEMA", raising=False)
    monkeypatch.delenv("LLMPLAN_JSON_SCHEMA_STRICT", raising=False)
    assert resolve_llmplan_json_schema_strict() is False

    # Even if strict=True is requested in auto mode, auto mode refuses a schema that closes params.
    monkeypatch.setenv("LLMPLAN_JSON_SCHEMA", "auto")
    monkeypatch.setenv("LLMPLAN_JSON_SCHEMA_STRICT", "true")
    formats = iter_llm_plan_response_formats()
    assert formats[0][0] == "json_schema"
    assert formats[0][1]["json_schema"]["strict"] is False
    assert schema_supports_open_component_params(formats[0][1]["json_schema"]["schema"]) is True
    assert formats[1][0] == "json_object"

    # Simulate a provider that enforces the sent response_format schema on components[].params.
    captured_formats = []
    plan_payload = {
        "mode": "build",
        "components": [{
            "component_type": "ROOF",
            "relative_position": {"x": 0, "y": 4, "z": 0},
            "dimensions": {"width": 17, "depth": 17, "height": 8},
            "params": {
                "roof_type": "hip",
                "roof_slope_profile": "power",
                "roof_profile_exponent": 2.2,
                "corner_lift": 3,
                "corner_lift_extent": 0.4,
                "corner_lift_exponent": 2.0,
            },
        }],
    }

    class FakeCompletions:
        def create(self, *, model, messages, response_format, temperature, **kwargs):
            captured_formats.append(response_format)
            if response_format.get("type") == "json_schema":
                schema = response_format["json_schema"]["schema"]
                if not schema_supports_open_component_params(schema):
                    # Closed strict schema strips params!
                    stripped = copy.deepcopy(plan_payload)
                    stripped["components"][0]["params"] = {}
                    return SimpleNamespace(choices=[SimpleNamespace(message=SimpleNamespace(content=json.dumps(stripped)))])
            return SimpleNamespace(choices=[SimpleNamespace(message=SimpleNamespace(content=json.dumps(plan_payload)))])

    fake_client = SimpleNamespace(chat=SimpleNamespace(completions=FakeCompletions()))
    response, label = call_chat_with_llm_plan_response_formats(
        fake_client,
        model="gpt-test",
        messages=[{"role": "user", "content": "hip roof with power profile and upturned corners"}],
        temperature=0.3,
        call_with_timeout=lambda fn, _t: fn(),
        timeout_sec=10.0,
        prefer_json_object=False,
    )
    assert label == "json_schema"
    parsed = json.loads(response.choices[0].message.content)
    roof_params = parsed["components"][0]["params"]
    assert roof_params["roof_slope_profile"] == "power"
    assert roof_params["roof_profile_exponent"] == 2.2
    assert roof_params["corner_lift"] == 3
    assert roof_params["corner_lift_extent"] == 0.4
    assert roof_params["corner_lift_exponent"] == 2.0

    # Also verify provider rejection of loose json_schema falls back to json_object cleanly.
    class RejectingCompletions:
        def create(self, *, model, messages, response_format, temperature, **kwargs):
            if response_format.get("type") == "json_schema":
                err = RuntimeError("json_schema not supported")
                err.status_code = 400
                raise err
            return SimpleNamespace(choices=[SimpleNamespace(message=SimpleNamespace(content=json.dumps(plan_payload)))])

    fallback_client = SimpleNamespace(chat=SimpleNamespace(completions=RejectingCompletions()))
    resp2, label2 = call_chat_with_llm_plan_response_formats(
        fallback_client,
        model="gpt-test",
        messages=[{"role": "user", "content": "hip roof"}],
        temperature=0.3,
        call_with_timeout=lambda fn, _t: fn(),
        timeout_sec=10.0,
        prefer_json_object=False,
    )
    assert label2 == "json_object"
    assert json.loads(resp2.choices[0].message.content)["components"][0]["params"]["corner_lift"] == 3


def test_corner_lift_model_and_normalization_preserve_design():
    params = {
        "component_id": "roof", "host_id": "body", "roof_type": "pyramid", "roof_height": 9,
        "roof_slope_profile": "power", "roof_profile_exponent": 2.0,
        "corner_lift": 3.5, "corner_lift_extent": 0.4, "corner_lift_exponent": 2.2,
    }
    raw = copy.deepcopy(params)
    component = {"component_type": "ROOF", "relative_position": {"x": 0, "y": 4, "z": 0},
                 "dimensions": {"width": 17, "depth": 17, "height": 9}, "params": params}
    assert ComponentModel.model_validate(component).params == raw
    plan = {"mode": "build", "style_profile": "novel_fictional_style", "components": [component]}
    normalized = _normalize_llm_plan_output(copy.deepcopy(plan), req=None, building_profile=None)
    result = next(c for c in normalized["components"] if c["component_type"] == "ROOF")["params"]
    for key in ("corner_lift", "corner_lift_extent", "corner_lift_exponent"):
        assert result[key] == raw[key]
        assert result["design_sources"][key] == "AI_PLANNED"


def test_explicit_on_strict_true_raises_config_error_and_prefer_json_object_respects_on(monkeypatch):
    from types import SimpleNamespace
    from app.models.llm_plan_json_schema import (
        call_chat_with_llm_plan_response_formats,
        iter_llm_plan_response_formats,
    )

    monkeypatch.setenv("LLMPLAN_JSON_SCHEMA", "on")
    monkeypatch.setenv("LLMPLAN_JSON_SCHEMA_STRICT", "true")
    with pytest.raises(ValueError, match="closes components\\[\\]\\.params"):
        iter_llm_plan_response_formats()

    # Explicit LLMPLAN_JSON_SCHEMA=on with strict=false forces json_schema even if prefer_json_object=True.
    monkeypatch.setenv("LLMPLAN_JSON_SCHEMA_STRICT", "false")
    seen = []

    class RecordingCompletions:
        def create(self, *, model, messages, response_format, temperature, **kwargs):
            seen.append(response_format["type"])
            return SimpleNamespace(choices=[SimpleNamespace(message=SimpleNamespace(content='{"mode":"build","components":[]}'))])

    client = SimpleNamespace(chat=SimpleNamespace(completions=RecordingCompletions()))
    _resp, label = call_chat_with_llm_plan_response_formats(
        client,
        model="gpt-test",
        messages=[{"role": "user", "content": "roof"}],
        temperature=0.2,
        call_with_timeout=lambda fn, _t: fn(),
        timeout_sec=10.0,
        prefer_json_object=True,
    )
    assert label == "json_schema"
    assert seen == ["json_schema"]


def test_roof_ridge_components_schema_prompt_and_normalization_c21():
    from app.models.roof_profile import profile_json_properties
    from app.services.llm_plan_system_prompt import _CORE

    props = profile_json_properties()
    assert "roof_ridge_components" in props
    assert "oneOf" in props["roof_ridge_components"]
    assert "roof_ridge_components" in _CORE
    assert "apex_finial" in _CORE and "ridge_terminal" in _CORE

    specs = [
        {"role": "ridge_crest", "material": "minecraft:polished_deepslate", "height": 2, "width": 3, "profile": "stepped"},
        {"role": "ridge_terminal", "material": "minecraft:deepslate_brick_stairs", "end_style": "upturned", "height": 2, "strict_attachment": True},
    ]
    params = {
        "component_id": "roof", "host_id": "body", "roof_type": "gable", "roof_height": 6,
        "roof_ridge_components": copy.deepcopy(specs),
    }
    component = {"component_type": "ROOF", "relative_position": {"x": 0, "y": 4, "z": 0},
                 "dimensions": {"width": 15, "depth": 11, "height": 6}, "params": params}
    assert ComponentModel.model_validate(component).params["roof_ridge_components"] == specs
    plan = {"mode": "build", "style_profile": "novel_fictional_style", "components": [component]}
    normalized = _normalize_llm_plan_output(copy.deepcopy(plan), req=None, building_profile=None)
    result = next(c for c in normalized["components"] if c["component_type"] == "ROOF")["params"]
    assert result["roof_ridge_components"] == specs
    assert result["design_sources"]["roof_ridge_components"] == "AI_PLANNED"





def test_roof_topology_components_c4_schema_and_validation():
    from app.models.roof_profile import profile_json_properties, validate_roof_profile
    props = profile_json_properties()
    assert "roof_topology_components" in props
    # Valid opt-out and valid specs pass
    validate_roof_profile({"roof_topology_components": "none"})
    validate_roof_profile({"roof_topology_components": [
        {"kind": "gable_infill", "material": "minecraft:white_concrete"},
        {"kind": "eave_trim", "target_edge_kinds": ["EAVE", "INNER_EAVE"], "profile": "stepped", "width": 2, "height": 2},
        {"kind": "component_array", "spacing": 3.0, "endpoint_policy": "exclude", "vertical_offset": -1},
        {"kind": "library_instance", "asset_id": "chinese_dougong_small", "mirror_x": True, "rotation_steps": 1},
    ]})
    # Invalid library_instance without asset_id fails
    with pytest.raises(ValueError, match="asset_id"):
        validate_roof_profile({"roof_topology_components": [{"kind": "library_instance"}]})
    # Unknown key fails
    with pytest.raises(ValueError, match="unknown key"):
        validate_roof_profile({"roof_topology_components": [{"kind": "gable_infill", "bogus": 1}]})
    # C.4.1 Task 5: per-kind capability matrix & strict null/type/conflict checks
    validate_roof_profile({"roof_topology_components": [
        {"kind": "library_instance", "attachment_domain": "edge", "asset_id": "chinese_dougong_small",
         "target_edge_kinds": ["EAVE"], "spacing": 4.0, "endpoint_policy": "exclude"},
    ]})
    with pytest.raises(ValueError, match="explicit null"):
        validate_roof_profile({"roof_topology_components": [{"kind": "eave_trim", "profile": None}]})
    with pytest.raises(ValueError, match="not consumed"):
        validate_roof_profile({"roof_topology_components": [{"kind": "gable_infill", "spacing": 3.0}]})
    with pytest.raises(ValueError, match="unknown EdgeKind"):
        validate_roof_profile({"roof_topology_components": [{"kind": "edge_sweep", "target_edge_kinds": ["NOPE"]}]})
    with pytest.raises(ValueError, match="conflicts with explicit gable_walls=false"):
        validate_roof_profile({"gable_walls": False, "roof_topology_components": [{"kind": "gable_infill", "material": "minecraft:white_concrete"}]})
    # D.0 Task 0.4 & Task 7: locked non-slab slab_cap bypass rejected + multi-tier contract parity
    with pytest.raises(ValueError, match="slab_cap"):
        validate_roof_profile({"roof_topology_components": [{"kind": "edge_sweep", "profile": "slab_cap", "material": "minecraft:oak_log[axis=y]"}]})
    validate_roof_profile({"roof_tier_id": "tier_1", "roof_tier_order": 1, "roof_tier_relation": "stacked"})
    with pytest.raises(ValueError, match="roof_tier_relation"):
        validate_roof_profile({"roof_tier_relation": "bogus"})
