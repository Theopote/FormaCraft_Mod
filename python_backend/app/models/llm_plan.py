"""
Pydantic contract for LlmPlan JSON returned by the LLM (post-normalization).

Aligned with Java com.formacraft.common.llm.dto.LlmPlan and LlmPlanParser rules.
Validation runs in Python after _normalize_llm_plan_output(); failures surface as 502
with concrete field paths — do not rely on Java LlmPlanParser to repair bad output.
"""
from __future__ import annotations

import json
from typing import Any, Dict, List, Literal, Optional

from pydantic import BaseModel, ConfigDict, Field, ValidationError, field_validator, model_validator

from .building_genome import BuildingGenome

_COMPONENT_REQUEST_PREFIX = "component_request:"
_GROUP_REQUEST_PREFIX = "group_request:"

_FACADE_COMPONENT_TYPES = frozenset({
    "FACADE_WINDOWS",
    "FACADE",
    "WALL_FACADE",
})

_PLANAR_COMPONENT_TYPES = frozenset({
    "COURTYARD",
    "COURTYARD_SPACE",
    "PATH",
    "ROAD",
    "PAVING",
    "PLAZA",
    "PLAZA_CORE",
    "TERRACE",
    "TERRACE_PLAZA",
    "FLOOR",
    "GROUND",
    "TERRAIN",
    "PARKING",
    "GARDEN",
})

Facing = Literal["NORTH", "SOUTH", "EAST", "WEST"]
Symmetry = Literal["NONE", "MIRROR_X", "MIRROR_Z", "RADIAL"]
TerrainStrategy = Literal["PRESERVE", "ADAPTIVE", "TERRACE", "FLATTEN"]
LlmPlanMode = Literal["build", "patch"]
SkeletonType = Literal[
    "LINEAR_PATH",
    "RADIAL_RING",
    "RADIAL_SPOKE",
    "GRID",
    "GRID_BAY",
    "COMPOUND",
    "COURTYARD",
    "PATH_POLYLINE",
    "SPAN_SUSPENSION",
    "VERTICAL_TAPER",
    "VERTICAL_STACK",
    "PERIMETER_LOOP",
    "ENCLOSURE",
]


class LlmPlanValidationError(Exception):
    """Raised when normalized LlmPlan JSON fails Pydantic / business-rule validation."""

    def __init__(self, errors: List[str]):
        self.errors = errors
        super().__init__("; ".join(errors))


class Vec3iModel(BaseModel):
    model_config = ConfigDict(extra="forbid")

    x: int
    y: int
    z: int


class DimensionsModel(BaseModel):
    model_config = ConfigDict(extra="forbid")

    width: int = Field(le=512)
    depth: int = Field(le=512)
    height: int = Field(le=384)


class GlobalConstraintsModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    facing: Optional[Facing] = None
    symmetry: Optional[Symmetry] = None
    terrain_strategy: Optional[TerrainStrategy] = None


class SlotModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    slot_id: str = Field(min_length=1)
    anchor: Vec3iModel
    facing: Optional[Facing] = None
    program: Optional[str] = None
    component_preset_id: Optional[str] = None
    component_preset: Optional[str] = None


class LayoutModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    skeleton_type: Optional[SkeletonType] = None
    path_based: Optional[bool] = None
    slots: Optional[List[SlotModel]] = None

    @field_validator("skeleton_type", mode="before")
    @classmethod
    def coerce_skeleton_type(cls, value: Any) -> Any:
        """Map invented LLM labels (TOWER_SHAFT…) onto the closed SkeletonType enum."""
        if value is None or isinstance(value, str) and not value.strip():
            return None
        text = str(value).strip().upper().replace("-", "_").replace(" ", "_")
        allowed = {
            "LINEAR_PATH", "RADIAL_RING", "RADIAL_SPOKE", "GRID", "GRID_BAY", "COMPOUND",
            "COURTYARD", "PATH_POLYLINE", "SPAN_SUSPENSION", "VERTICAL_TAPER",
            "VERTICAL_STACK", "PERIMETER_LOOP", "ENCLOSURE",
        }
        if text in allowed:
            return text
        aliases = {
            "TOWER_SHAFT": "VERTICAL_STACK",
            "TOWER": "VERTICAL_STACK",
            "SHAFT": "VERTICAL_STACK",
            "VERTICAL": "VERTICAL_STACK",
            "STACK": "VERTICAL_STACK",
            "TAPER": "VERTICAL_TAPER",
            "LINEAR": "LINEAR_PATH",
            "PATH": "LINEAR_PATH",
            "RADIAL": "RADIAL_RING",
            "RING": "RADIAL_RING",
            "SPOKE": "RADIAL_SPOKE",
            "BRIDGE": "SPAN_SUSPENSION",
            "SUSPENSION": "SPAN_SUSPENSION",
            "COURT": "COURTYARD",
            "YARD": "COURTYARD",
            "LOOP": "PERIMETER_LOOP",
            "WALL": "ENCLOSURE",
            "BAY": "GRID_BAY",
            "CLUSTER": "COMPOUND",
            "CLUSTERED": "COMPOUND",
        }
        if text in aliases:
            return aliases[text]
        for alias, canonical in aliases.items():
            if alias in text:
                return canonical
        return "COMPOUND"

    @model_validator(mode="after")
    def validate_slots(self) -> "LayoutModel":
        slots = self.slots
        if not slots:
            return self
        seen: set[str] = set()
        for slot in slots:
            sid = slot.slot_id.strip()
            if sid in seen:
                raise ValueError(f"duplicate slot_id: {sid}")
            seen.add(sid)
        return self


class PatchBlockModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    action: Optional[str] = None
    dx: int
    dy: int
    dz: int
    targetBlock: Optional[str] = None


class PatchBlockSectionModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    origin: Vec3iModel
    blocks: List[PatchBlockModel] = Field(min_length=1)


class StyleAttributesModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    wall_color: Optional[str] = None
    wall_material: Optional[str] = None
    roof_color: Optional[str] = None
    roof_material: Optional[str] = None
    accent_material: Optional[str] = None
    floor_material: Optional[str] = None
    decorative_elements: Optional[List[str]] = None
    custom_attributes: Optional[Dict[str, str]] = None
    palette: Optional[Dict[str, str]] = None
    materials: Optional[Dict[str, str]] = None
    block_palette: Optional[Dict[str, str]] = None
    primary_material: Optional[str] = None
    roof_form: Optional[str] = None

    @field_validator("palette", "materials", "block_palette", mode="before")
    @classmethod
    def reject_string_maps(cls, value: Any) -> Any:
        """Preset IDs must live on style_profile; these fields are role→block maps only."""
        if isinstance(value, str):
            raise ValueError(
                "must be an object mapping roles to block ids "
                "(put palette preset ids on style_profile, not here)"
            )
        return value


class CapabilityGapModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    code: Optional[str] = None
    message: Optional[str] = None
    path: Optional[str] = None
    suggestions: Optional[List[str]] = None


class ComponentModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    component_type: str = Field(min_length=1)
    slot_id: Optional[str] = None
    relative_position: Vec3iModel
    dimensions: DimensionsModel
    features: List[str] = Field(default_factory=list)
    params: Dict[str, Any] = Field(default_factory=dict)

    @model_validator(mode="after")
    def validate_roof_profile(self) -> "ComponentModel":
        from .roof_profile import validate_roof_profile
        validate_roof_profile(self.params)
        return self

    @model_validator(mode="after")
    def validate_fbd_authority(self) -> "ComponentModel":
        if '_server_fbd_compilation' in self.params:
            raise ValueError('FBD server compilation metadata is reserved')
        if 'fbd_program' not in self.params:
            return self
        if self.component_type != 'ASSEMBLY':
            raise ValueError('fbd_program requires component_type=ASSEMBLY')
        for alternative in ('assembly', 'ops', 'graph', 'components', 'macro', 'preset', 'presetId', 'skeleton'):
            if alternative in self.params:
                raise ValueError(f'fbd_program cannot coexist with {alternative}')
        program = self.params['fbd_program']
        if not isinstance(program, dict) or program.get('dialect') != 'fbd/0':
            raise ValueError('fbd_program requires an fbd/0 object')
        if self.params.get('generation_authority', 'ASSEMBLY') != 'ASSEMBLY':
            raise ValueError('FBD generation_authority must be ASSEMBLY')
        # Java is authoritative for AST fields, types, expansion and geometry budgets.
        return self

    @field_validator("features", mode="before")
    @classmethod
    def validate_features(cls, value: Any) -> List[str]:
        if value is None:
            return []
        if not isinstance(value, list):
            raise ValueError("features must be a list")
        out: List[str] = []
        for idx, item in enumerate(value):
            if item is None:
                continue
            if isinstance(item, dict):
                if "component_request" in item:
                    payload = item.get("component_request")
                    if payload is not None and not isinstance(payload, dict):
                        raise ValueError(
                            f"features[{idx}].component_request must be object, "
                            f"not {type(payload).__name__}"
                        )
                if "group_request" in item:
                    payload = item.get("group_request")
                    if payload is not None and not isinstance(payload, dict):
                        raise ValueError(
                            f"features[{idx}].group_request must be object, "
                            f"not {type(payload).__name__}"
                        )
                try:
                    out.append(json.dumps(item, ensure_ascii=False))
                except Exception:
                    out.append(str(item))
                continue
            text = str(item)
            if text.startswith(_COMPONENT_REQUEST_PREFIX):
                _validate_prefixed_json_payload(
                    text,
                    _COMPONENT_REQUEST_PREFIX,
                    f"features[{idx}].component_request",
                )
            elif text.startswith(_GROUP_REQUEST_PREFIX):
                _validate_prefixed_json_payload(
                    text,
                    _GROUP_REQUEST_PREFIX,
                    f"features[{idx}].group_request",
                )
            out.append(text)
        return out

    @model_validator(mode="after")
    def validate_dimensions_for_type(self) -> "ComponentModel":
        ctype = (self.component_type or "").upper()
        dims = self.dimensions
        is_planar = ctype in _PLANAR_COMPONENT_TYPES
        is_facade = ctype in _FACADE_COMPONENT_TYPES

        if dims.width <= 0:
            raise ValueError("dimensions.width must be > 0")

        if is_facade:
            if dims.depth < 0:
                raise ValueError("dimensions.depth must be >= 0 for facade components")
        elif dims.depth <= 0:
            raise ValueError("dimensions.depth must be > 0")

        if is_planar:
            if dims.height < 0:
                raise ValueError("dimensions.height must be >= 0 for planar components")
        elif dims.height <= 0:
            raise ValueError("dimensions.height must be > 0")

        # B-05: Bound component relative offsets to match Java PatchExecutor / LlmPlanParser caps.
        rp = self.relative_position
        if abs(rp.x) > 512 or abs(rp.z) > 512 or abs(rp.y) > 384:
            raise ValueError("relative_position exceeds hard bounds (max |x|,|z|<=512, |y|<=384)")

        return self


class LlmPlanModel(BaseModel):
    model_config = ConfigDict(extra="allow")

    mode: LlmPlanMode
    style_profile: Optional[str] = None
    anchor: Vec3iModel
    global_constraints: Optional[GlobalConstraintsModel] = None
    layout: Optional[LayoutModel] = None
    components: Optional[List[ComponentModel]] = Field(default=None, max_length=512)
    genome: Optional[BuildingGenome] = None
    style_attributes: Optional[StyleAttributesModel] = None
    distinguishing_features: Optional[List[str]] = None
    proportion_hints: Optional[Dict[str, Any]] = None
    alignment_and_symmetry: Optional[Dict[str, Any]] = None
    target_slot_id: Optional[str] = None
    allowed_area: Optional[str] = None
    patch: Optional[PatchBlockSectionModel] = None
    plan_program: Optional[Dict[str, Any]] = None
    plan_skeleton: Optional[Dict[str, Any]] = None
    plan_status: Optional[str] = None
    error: Optional[str] = None
    capability_gap: Optional[CapabilityGapModel] = None

    @model_validator(mode="after")
    def validate_total_volume_budget(self) -> "LlmPlanModel":
        # B-05: Cap aggregate component bounding volume to prevent memory/tick DoS from 512x512x384 plans.
        if self.components:
            total_volume = sum(
                c.dimensions.width * max(1, c.dimensions.depth) * max(1, c.dimensions.height)
                for c in self.components
            )
            if total_volume > 4_000_000:
                raise ValueError(
                    f"total component bounding volume {total_volume} exceeds hard budget (max 4000000)"
                )
        return self

    @model_validator(mode="after")
    def validate_patch_mode(self) -> "LlmPlanModel":
        if self.mode != "patch":
            return self
        has_components = bool(self.components)
        has_block_patch = bool(self.patch and self.patch.blocks)
        if not has_components and not has_block_patch:
            raise ValueError("mode=patch requires either components[] or patch.blocks[]")
        return self

    @model_validator(mode="after")
    def validate_build_has_geometry(self) -> "LlmPlanModel":
        if self.mode != "build":
            return self
        status = (self.plan_status or "").strip().lower()
        if status in ("capability_gap", "error") or self.capability_gap is not None:
            return self
        has_components = bool(self.components)
        has_program = bool(self.plan_program) or bool(self.plan_skeleton)
        has_patch = bool(self.patch and self.patch.blocks)
        if not has_components and not has_program and not has_patch:
            raise ValueError(
                "mode=build requires non-empty components[] "
                "(or plan_program / plan_skeleton / capability_gap)"
            )
        return self


def _validate_prefixed_json_payload(text: str, prefix: str, field_name: str) -> None:
    payload_text = text[len(prefix):]
    try:
        parsed = json.loads(payload_text)
    except json.JSONDecodeError as exc:
        raise ValueError(f"{field_name} payload is not valid JSON: {exc.msg}") from exc
    if not isinstance(parsed, dict):
        raise ValueError(f"{field_name} must be object, not {type(parsed).__name__}")


def format_pydantic_errors(exc: ValidationError) -> List[str]:
    messages: List[str] = []
    for err in exc.errors():
        path = _format_error_location(err.get("loc", ()))
        msg = str(err.get("msg", "invalid value"))
        if path:
            messages.append(f"{path}: {msg}")
        else:
            messages.append(msg)
    return messages


def _format_error_location(loc: tuple[Any, ...]) -> str:
    parts: List[str] = []
    for item in loc:
        if isinstance(item, int):
            parts.append(f"[{item}]")
        elif not parts:
            parts.append(str(item))
        else:
            parts.append(f".{item}")
    return "".join(parts)


def validate_llm_plan_dict(plan: Dict[str, Any]) -> Dict[str, Any]:
    """
    Validate a normalized LlmPlan dict. Returns the same dict on success.
    Raises LlmPlanValidationError with field paths on failure.
    """
    if not isinstance(plan, dict):
        raise LlmPlanValidationError(["root: must be object"])
    try:
        LlmPlanModel.model_validate(plan)
    except ValidationError as exc:
        raise LlmPlanValidationError(format_pydantic_errors(exc)) from exc
    return plan
