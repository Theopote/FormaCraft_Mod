"""Regression tests for P0/P1 findings from review-2026-12-13.md (B-01, B-02, B-03)."""

from types import SimpleNamespace
from fastapi.testclient import TestClient

from app.main import app
from app.services.llm_client import resolve_api_key, resolve_base_url


def test_b01_loopback_blocks_cross_origin_and_dns_rebinding(monkeypatch):
    monkeypatch.delenv("FORMACRAFT_ORCHESTRATOR_SECRET", raising=False)
    monkeypatch.delenv("FORMACRAFT_CORS_ORIGINS", raising=False)
    client = TestClient(app)

    # Non-browser loopback client without Origin passes
    r_ok = client.get("/health")
    assert r_ok.status_code == 200

    # Cross-origin browser request to loopback is blocked (403)
    r_csrf = client.post("/build", json={"request": "house"}, headers={"Origin": "https://evil.example"})
    assert r_csrf.status_code == 403

    # DNS rebinding with non-loopback Host header is blocked (403)
    r_rebind = client.post("/build", json={"request": "house"}, headers={"Host": "evil.example:8000"})
    assert r_rebind.status_code == 403

    # Explicitly allowlisted Origin in FORMACRAFT_CORS_ORIGINS is permitted past auth
    monkeypatch.setenv("FORMACRAFT_CORS_ORIGINS", "http://localhost:3000")
    r_allow = client.get("/health", headers={"Origin": "http://localhost:3000"})
    assert r_allow.status_code == 200


def test_b02_env_api_key_never_sent_to_request_base_url(monkeypatch):
    monkeypatch.setenv("OPENAI_API_KEY", "sk-server-secret")
    monkeypatch.delenv("LLM_BASE_URL", raising=False)
    monkeypatch.delenv("OPENAI_BASE_URL", raising=False)

    # Without custom llmBaseUrl, env key is used normally
    req_default = SimpleNamespace(apiKey=None, llmBaseUrl=None, llmProvider="openai")
    assert resolve_api_key(req_default) == "sk-server-secret"

    # With custom request llmBaseUrl and NO req.apiKey, server env key MUST NOT leak
    req_attacker = SimpleNamespace(apiKey=None, llmBaseUrl="https://attacker.example/v1", llmProvider="openai")
    assert resolve_api_key(req_attacker) is None

    # With custom request llmBaseUrl AND explicit req.apiKey, caller's own key is used
    req_own = SimpleNamespace(apiKey="sk-caller-own", llmBaseUrl="https://attacker.example/v1", llmProvider="openai")
    assert resolve_api_key(req_own) == "sk-caller-own"

    # SSRF / R2-04: metadata IP raises UnsafeUrlError (never returns None to reroute caller key to OpenAI)
    import pytest
    from app.services.url_safety import UnsafeUrlError
    req_ssrf = SimpleNamespace(apiKey="sk-caller", llmBaseUrl="http://169.254.169.254/latest/meta-data", llmProvider="openai")
    with pytest.raises(UnsafeUrlError):
        resolve_base_url(req_ssrf)

    # Local provider (ollama) is still allowed to target loopback
    req_ollama = SimpleNamespace(apiKey=None, llmBaseUrl="http://127.0.0.1:11434/v1", llmProvider="ollama")
    assert resolve_base_url(req_ollama) == "http://127.0.0.1:11434/v1"


def test_b03_empty_build_request_returns_400(monkeypatch):
    monkeypatch.delenv("FORMACRAFT_ORCHESTRATOR_SECRET", raising=False)
    client = TestClient(app)
    r = client.post("/build", json={})
    assert r.status_code == 400


def test_b05_llm_plan_rejects_oversized_dimensions():
    import pytest
    from app.models.llm_plan import validate_llm_plan_dict, LlmPlanValidationError

    bad_plan = {
        "mode": "build",
        "anchor": {"x": 0, "y": 64, "z": 0},
        "components": [
            {
                "component_type": "MASS_MAIN",
                "relative_position": {"x": 0, "y": 0, "z": 0},
                "dimensions": {"width": 9999, "depth": 10, "height": 10},
                "features": [],
                "params": {},
            }
        ],
    }
    with pytest.raises(LlmPlanValidationError):
        validate_llm_plan_dict(bad_plan)


def test_b08_edit_building_fails_honestly_without_llm_key(monkeypatch):
    monkeypatch.delenv("FORMACRAFT_ORCHESTRATOR_SECRET", raising=False)
    monkeypatch.delenv("OPENAI_API_KEY", raising=False)
    client = TestClient(app)
    r = client.post(
        "/edit/building",
        json={
            "buildingId": "b1",
            "currentBuildingSpec": {
                "type": "house",
                "footprint": {"shape": "rectangle", "width": 8, "depth": 6},
                "height": 6,
                "style": "modern",
            },
            "editCommand": "make it taller",
        },
    )
    assert r.status_code == 502


def test_b06_evaluate_capability_rejects_unknown_component_type():
    from app.services.generation_capability import evaluate_capability

    plan = {
        "mode": "build",
        "anchor": {"x": 0, "y": 64, "z": 0},
        "components": [
            {
                "id": "ufo_1",
                "component_type": "FLYING_SAUCER",
                "relative_position": {"x": 0, "y": 0, "z": 0},
                "dimensions": {"width": 10, "depth": 10, "height": 6},
                "features": [],
                "params": {},
            }
        ],
    }
    errors = evaluate_capability(plan)
    assert any("unknown component_type='FLYING_SAUCER'" in e for e in errors)


def test_b07_missing_api_key_humanized_message():
    from app.services.llm_error_humanizer import humanize_llm_exception

    msg = humanize_llm_exception(RuntimeError("OpenAI/LLM client not available (missing API key?)"))
    assert "OPENAI_API_KEY" in msg
    assert "LlmPlan" in msg


def test_r2_03_provider_isolation_and_deepseek_key(monkeypatch):
    monkeypatch.setenv("OPENAI_API_KEY", "sk-openai-only")
    monkeypatch.delenv("DEEPSEEK_API_KEY", raising=False)
    monkeypatch.delenv("LLM_PROVIDER", raising=False)

    # Request switching llmProvider to deepseek must NOT receive OPENAI_API_KEY
    req_ds = SimpleNamespace(apiKey=None, llmBaseUrl=None, llmProvider="deepseek")
    assert resolve_api_key(req_ds) is None

    # Setting DEEPSEEK_API_KEY works for deepseek
    monkeypatch.setenv("DEEPSEEK_API_KEY", "sk-ds-secret")
    assert resolve_api_key(req_ds) == "sk-ds-secret"


def test_r3_05_custom_env_base_url_does_not_leak_other_provider_key(monkeypatch):
    from types import SimpleNamespace
    from app.services.llm_client import resolve_api_key

    monkeypatch.setenv("LLM_BASE_URL", "https://proxy.example/v1")
    monkeypatch.setenv("OPENAI_API_KEY", "sk-proxy-key")
    monkeypatch.setenv("DEEPSEEK_API_KEY", "sk-ds-secret")
    monkeypatch.delenv("LLM_PROVIDER", raising=False)

    # Matching env LLM_BASE_URL while switching llmProvider to deepseek must NOT send DEEPSEEK_API_KEY to LLM_BASE_URL
    req_mismatch = SimpleNamespace(apiKey=None, llmBaseUrl="https://proxy.example/v1", llmProvider="deepseek")
    assert resolve_api_key(req_mismatch) is None

    # Legacy operator setup (LLM_BASE_URL + OPENAI_API_KEY, default provider) still works
    req_default = SimpleNamespace(apiKey=None, llmBaseUrl=None, llmProvider=None)
    assert resolve_api_key(req_default) == "sk-proxy-key"


def test_b02_edit_get_client_from_fields_blocks_ssrf():
    import pytest
    from app.services.llm_client import get_client_from_fields
    from app.services.url_safety import UnsafeUrlError

    with pytest.raises(UnsafeUrlError):
        get_client_from_fields("sk-caller", "openai", "http://169.254.169.254/latest/meta-data")


def test_d07_empty_component_type_rejected():
    from app.services.generation_capability import evaluate_capability

    plan = {
        "mode": "build",
        "anchor": {"x": 0, "y": 64, "z": 0},
        "components": [
            {
                "id": "blank_1",
                "component_type": "",
                "relative_position": {"x": 0, "y": 0, "z": 0},
                "dimensions": {"width": 6, "depth": 6, "height": 4},
                "features": [],
                "params": {},
            }
        ],
    }
    errors = evaluate_capability(plan)
    assert any("unknown component_type=''" in e for e in errors)


def test_b05_volume_and_relative_position_budgets():
    import pytest
    from app.models.llm_plan import validate_llm_plan_dict, LlmPlanValidationError

    # 300x300x100 = 9,000,000 > 4,000,000 budget even though each dimension <= 512x512x384
    huge_vol = {
        "mode": "build",
        "anchor": {"x": 0, "y": 64, "z": 0},
        "components": [
            {
                "component_type": "MASS_MAIN",
                "relative_position": {"x": 0, "y": 0, "z": 0},
                "dimensions": {"width": 300, "depth": 300, "height": 100},
                "features": [],
                "params": {},
            }
        ],
    }
    with pytest.raises(LlmPlanValidationError):
        validate_llm_plan_dict(huge_vol)

    # relative_position far outside +/-512
    far_offset = {
        "mode": "build",
        "anchor": {"x": 0, "y": 64, "z": 0},
        "components": [
            {
                "component_type": "MASS_MAIN",
                "relative_position": {"x": 5000, "y": 0, "z": 0},
                "dimensions": {"width": 10, "depth": 10, "height": 10},
                "features": [],
                "params": {},
            }
        ],
    }
    with pytest.raises(LlmPlanValidationError):
        validate_llm_plan_dict(far_offset)




