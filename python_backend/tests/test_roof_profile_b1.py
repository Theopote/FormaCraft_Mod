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
