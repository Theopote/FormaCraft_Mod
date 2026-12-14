"""
OpenAI-style JSON Schema for LlmPlan response_format.

Used by generate_llm_plan() (with json_object fallback) and probe_json_schema_support.py.
"""
from __future__ import annotations

import logging
import os
from .roof_profile import profile_json_properties
from typing import Any, Dict, List, Tuple

logger = logging.getLogger(__name__)

try:
    from openai import BadRequestError as OpenAIBadRequestError
except Exception:  # pragma: no cover - optional dependency shape
    OpenAIBadRequestError = None  # type: ignore[misc, assignment]


def _vec3i_schema() -> Dict[str, Any]:
    return {
        "type": "object",
        "properties": {
            "x": {"type": "integer"},
            "y": {"type": "integer"},
            "z": {"type": "integer"},
        },
        "required": ["x", "y", "z"],
        "additionalProperties": False,
    }


def _dimensions_schema() -> Dict[str, Any]:
    return {
        "type": "object",
        "properties": {
            "width": {"type": "integer"},
            "depth": {"type": "integer"},
            "height": {"type": "integer"},
        },
        "required": ["width", "depth", "height"],
        "additionalProperties": False,
    }


def _feature_item_schema(*, strict: bool) -> Dict[str, Any]:
    if strict:
        return {
            "type": "object",
            "properties": {
                "component_request": {
                    "type": "object",
                    "properties": {},
                    "additionalProperties": False,
                },
                "group_request": {
                    "type": "object",
                    "properties": {},
                    "additionalProperties": False,
                },
            },
            "required": ["component_request", "group_request"],
            "additionalProperties": False,
        }
    return {
        "anyOf": [
            {"type": "string"},
            {
                "type": "object",
                "properties": {
                    "component_request": {"type": "object", "additionalProperties": True},
                    "group_request": {"type": "object", "additionalProperties": True},
                },
                "additionalProperties": True,
            },
        ]
    }


def _component_schema(*, strict: bool) -> Dict[str, Any]:
    if strict:
        return {
            "type": "object",
            "properties": {
                "component_type": {"type": "string"},
                "slot_id": {"type": ["string", "null"]},
                "relative_position": _vec3i_schema(),
                "dimensions": _dimensions_schema(),
                "features": {
                    "type": "array",
                    "items": {"type": "string"},
                },
                "params": {
                    "type": "object",
                    "properties": {},
                    "additionalProperties": False,
                },
            },
            "required": [
                "component_type",
                "slot_id",
                "relative_position",
                "dimensions",
                "features",
                "params",
            ],
            "additionalProperties": False,
        }
    return {
        "type": "object",
        "properties": {
            "component_type": {"type": "string"},
            "slot_id": {"type": "string"},
            "relative_position": _vec3i_schema(),
            "dimensions": _dimensions_schema(),
            "features": {
                "type": "array",
                "items": _feature_item_schema(strict=False),
            },
            "params": {"type": "object", "properties": profile_json_properties(),
                "additionalProperties": True},
        },
        "required": ["component_type", "relative_position", "dimensions"],
        "additionalProperties": True,
    }


def build_llm_plan_json_schema(*, strict: bool = True) -> Dict[str, Any]:
    """
    JSON Schema for LlmPlan.

    strict=True: minimal strict-mode-compatible core (mode, anchor, components).
    strict=False: broader schema for providers that support loose json_schema.
    """
    if strict:
        return {
            "type": "object",
            "properties": {
                "mode": {"type": "string", "enum": ["build", "patch"]},
                "style_profile": {"type": ["string", "null"]},
                "anchor": _vec3i_schema(),
                "components": {
                    "type": ["array", "null"],
                    "items": _component_schema(strict=True),
                },
                "global_constraints": {
                    "type": ["object", "null"],
                    "properties": {},
                    "additionalProperties": False,
                },
                "layout": {
                    "type": ["object", "null"],
                    "properties": {},
                    "additionalProperties": False,
                },
                "genome": {
                    "type": ["object", "null"],
                    "properties": {},
                    "additionalProperties": False,
                },
                "style_attributes": {
                    "type": ["object", "null"],
                    "properties": {},
                    "additionalProperties": False,
                },
                "patch": {
                    "type": ["object", "null"],
                    "properties": {},
                    "additionalProperties": False,
                },
            },
            "required": [
                "mode",
                "style_profile",
                "anchor",
                "components",
                "global_constraints",
                "layout",
                "genome",
                "style_attributes",
                "patch",
            ],
            "additionalProperties": False,
        }

    return {
        "type": "object",
        "properties": {
            "mode": {"type": "string", "enum": ["build", "patch"]},
            "style_profile": {"type": "string"},
            "anchor": _vec3i_schema(),
            "global_constraints": {"type": "object", "additionalProperties": True},
            "layout": {"type": "object", "additionalProperties": True},
            "components": {
                "type": "array",
                "items": _component_schema(strict=False),
            },
            "genome": {"type": "object", "additionalProperties": True},
            "style_attributes": {"type": "object", "additionalProperties": True},
            "target_slot_id": {"type": "string"},
            "allowed_area": {"type": "string"},
            "patch": {"type": "object", "additionalProperties": True},
            "plan_program": {"type": "object", "additionalProperties": True},
            "plan_skeleton": {"type": "object", "additionalProperties": True},
            "plan_status": {"type": "string"},
            "error": {"type": "string"},
            "capability_gap": {
                "type": "object",
                "properties": {
                    "code": {"type": "string"},
                    "message": {"type": "string"},
                    "path": {"type": "string"},
                    "suggestions": {
                        "type": "array",
                        "items": {"type": "string"},
                    },
                },
                "additionalProperties": True,
            },
            "plan_meta": {
                "type": "object",
                "additionalProperties": True,
                "description": "generation_mode, generation_authority, allow_compiler_satellites, design_requirements, capability_report",
                "properties": {
                    "generation_authority": {
                        "type": "string",
                        "enum": [
                            "COMPONENTS",
                            "TYPOLOGY",
                            "ASSEMBLY",
                            "CAPTURED_LIBRARY",
                            "SKELETON",
                        ],
                        "description": "Plan default; override per component via components[].params.generation_authority",
                    },
                    "allow_typology_empty_fallback": {
                        "type": "boolean",
                        "description": "Under COMPONENTS, allow typology when component base is empty",
                    },
                    "allow_structure_empty_fallback": {
                        "type": "boolean",
                        "description": "Under COMPONENTS, allow structure adaptor when component base is empty",
                    },
                    "design_requirements": {
                        "type": "object",
                        "additionalProperties": {"type": "string"},
                        "description": "facade/entrance/roof/crown -> REQUIRED|OPTIONAL|OMITTED|UNSPECIFIED",
                    },
                    "declared_intent": {
                        "type": "object",
                        "description": "LLM primary building-class judgement; keywords are only auxiliary hints",
                        "properties": {
                            "building_class": {
                                "type": "string",
                                "enum": ["generic", "tower_like", "gate", "garden", "temple"],
                            },
                            "confidence": {
                                "type": "number",
                                "minimum": 0,
                                "maximum": 1,
                            },
                        },
                        "required": ["building_class", "confidence"],
                        "additionalProperties": True,
                    },
                },
            },
            "design_sources": {
                "type": "object",
                "additionalProperties": {"type": "string"},
                "description": "param -> USER_EXPLICIT|AI_PLANNED|DERIVED_GEOMETRY|TECHNICAL_DEFAULT",
            },
        },
        "required": ["mode", "anchor"],
        "additionalProperties": True,
    }


def build_llm_plan_response_format(*, strict: bool = True) -> Dict[str, Any]:
    return {
        "type": "json_schema",
        "json_schema": {
            "name": "llm_plan",
            "strict": strict,
            "schema": build_llm_plan_json_schema(strict=strict),
        },
    }


JSON_OBJECT_RESPONSE_FORMAT: Dict[str, Any] = {"type": "json_object"}


def resolve_llmplan_json_schema_mode() -> str:
    """auto | on | off — whether to attempt json_schema before json_object."""
    return (os.getenv("LLMPLAN_JSON_SCHEMA") or "auto").strip().lower()


def resolve_llmplan_json_schema_strict() -> bool:
    """Use strict json_schema when true; loose schema when false (default false so open component params are expressible)."""
    value = (os.getenv("LLMPLAN_JSON_SCHEMA_STRICT") or "false").strip().lower()
    return value in ("1", "true", "yes", "on")


def schema_supports_open_component_params(schema: Dict[str, Any]) -> bool:
    """Return True only when components[].params can express open architectural parameters."""
    if not isinstance(schema, dict):
        return False
    components = (schema.get("properties") or {}).get("components") or {}
    items = components.get("items") or {}
    params = (items.get("properties") or {}).get("params") or {}
    return params.get("additionalProperties") is True


def iter_llm_plan_response_formats() -> List[Tuple[str, Dict[str, Any]]]:
    """
    Ordered response_format candidates for generate_llm_plan().

    - off: json_object only
    - on:  json_schema only (no fallback)
    - auto (default): open-params-capable json_schema then json_object fallback
    """
    mode = resolve_llmplan_json_schema_mode()
    if mode in ("off", "false", "0", "no"):
        return [("json_object", JSON_OBJECT_RESPONSE_FORMAT)]

    strict = resolve_llmplan_json_schema_strict()
    schema_format = build_llm_plan_response_format(strict=strict)
    if strict and not schema_supports_open_component_params(schema_format["json_schema"]["schema"]):
        if mode in ("on", "true", "1", "yes"):
            raise ValueError(
                "LLMPLAN_JSON_SCHEMA=on with LLMPLAN_JSON_SCHEMA_STRICT=true closes components[].params "
                "and cannot express open architectural parameters; set LLMPLAN_JSON_SCHEMA_STRICT=false "
                "or LLMPLAN_JSON_SCHEMA=auto"
            )
        logger.warning(
            "LlmPlan: strict json_schema closes components[].params; using loose json_schema with json_object fallback in auto mode"
        )
        schema_format = build_llm_plan_response_format(strict=False)

    schema_entry = ("json_schema", schema_format)
    if mode in ("on", "true", "1", "yes"):
        return [schema_entry]
    return [schema_entry, ("json_object", JSON_OBJECT_RESPONSE_FORMAT)]


def should_fallback_to_json_object(exc: BaseException) -> bool:
    """Retry with json_object only for provider/schema rejection, not auth/timeout."""
    if isinstance(exc, TimeoutError):
        return False
    if OpenAIBadRequestError is not None and isinstance(exc, OpenAIBadRequestError):
        return True

    msg = str(exc).lower()
    if any(token in msg for token in ("timed out", "timeout", "unauthorized", "authentication", "api key")):
        return False
    if "rate limit" in msg or "rate_limit" in msg:
        return False

    schema_markers = (
        "json_schema",
        "response_format",
        "structured output",
        "structured outputs",
        "invalid schema",
        "not supported",
        "unknown parameter",
        "unsupported",
    )
    if any(marker in msg for marker in schema_markers):
        return True

    # Unknown API errors during json_schema attempt: still try json_object once.
    return True


def call_chat_with_llm_plan_response_formats(
    client: Any,
    *,
    model: str,
    messages: List[Dict[str, Any]],
    temperature: float,
    call_with_timeout: Any,
    timeout_sec: float,
    prefer_json_object: bool = False,
    transient_retries: int = 0,
    max_tokens: int | None = None,
) -> Tuple[Any, str]:
    """
    Call chat.completions.create with json_schema first (if enabled), then json_object.

    When ``prefer_json_object`` is True (e.g. providers that do not support strict
    json_schema, like DeepSeek/Ollama), skip the json_schema attempt entirely to
    avoid a guaranteed-fail round-trip. Only takes effect in the ``auto`` mode
    (an explicit ``LLMPLAN_JSON_SCHEMA=on`` still forces json_schema).

    Returns (response, format_label).
    """
    if prefer_json_object and resolve_llmplan_json_schema_mode() == "auto":
        formats: List[Tuple[str, Dict[str, Any]]] = [("json_object", JSON_OBJECT_RESPONSE_FORMAT)]
    else:
        formats = iter_llm_plan_response_formats()
    last_exc: BaseException | None = None
    retries_left = max(0, min(1, transient_retries))

    for index, (label, response_format) in enumerate(formats):
        is_schema_attempt = label == "json_schema"
        try:
            attempt_timeout = timeout_sec
            attempt_messages = messages
            while True:
                try:
                    # Also bound the underlying HTTP call; the outer watchdog
                    # alone cannot cancel a blocked SDK worker.
                    from ..services.inference_call import remaining_call_timeout
                    call_timeout = remaining_call_timeout(attempt_timeout)
                    attempt_client = (client.with_options(timeout=call_timeout, max_retries=0)
                                      if callable(getattr(client, 'with_options', None)) else client)
                    response = call_with_timeout(
                        lambda rf=response_format, api=attempt_client, msgs=attempt_messages: api.chat.completions.create(
                            model=model, messages=msgs, response_format=rf, temperature=temperature,
                            **({"max_tokens": max_tokens} if max_tokens is not None else {})),
                        call_timeout,
                    )
                    break
                except Exception as failure:
                    status = getattr(failure, 'status_code', None)
                    transient = isinstance(failure, (TimeoutError, ConnectionError)) or type(failure).__name__ in (
                        'APITimeoutError', 'APIConnectionError') or status in (429, 500, 502, 503, 504)
                    if not transient or retries_left == 0:
                        raise
                    retries_left -= 1
                    retry_cap = float(os.getenv("LLM_RETRY_TIMEOUT_SEC", "120"))
                    attempt_timeout = min(timeout_sec, retry_cap)
                    attempt_messages = messages + [{'role': 'user', 'content':
                        'Retry with compact executable JSON. Keep every requested building, dimensions, '
                        'floor, roof, opening and circulation connection. Omit repeated prose, redundant '
                        'default params and optional ornament metadata. Use native semantic generators; '
                        'do not repeat verbose component_request queries for ordinary roofs, doors, '
                        'windows or railings. Return only the complete JSON object.'}]
                    logger.warning('LlmPlan: transient %s; retrying once with %.0fs limit',
                                   type(failure).__name__, attempt_timeout)
        except Exception as exc:
            last_exc = exc
            has_fallback = index + 1 < len(formats)
            if is_schema_attempt and has_fallback and should_fallback_to_json_object(exc):
                logger.warning(
                    "LlmPlan: json_schema rejected by provider (%s: %s); retrying json_object",
                    type(exc).__name__,
                    exc,
                )
                continue
            raise

        if is_schema_attempt:
            actual_strict = bool((response_format.get("json_schema") or {}).get("strict", False))
            logger.info(
                "LlmPlan: response_format=json_schema strict=%s",
                actual_strict,
            )
        elif len(formats) > 1:
            logger.warning("LlmPlan: using json_object fallback response_format")
        return response, label

    if last_exc is not None:
        raise last_exc
    raise RuntimeError("LlmPlan: no response_format candidates configured")
