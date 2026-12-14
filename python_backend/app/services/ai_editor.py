"""
Legacy AI Editor Service
兼容 CitySpec / BuildingSpec 的整份 spec 编辑；新编辑能力走 LlmPlan patch。
"""
import logging
import json
from typing import Optional
from types import SimpleNamespace


from ..models.city_spec import CitySpec
from ..models.building_spec import BuildingSpec
from .llm_client import get_client_from_fields, resolve_model


logger = logging.getLogger(__name__)


def _clamp_temperature(v: Optional[float], default: float) -> float:
    try:
        if v is None:
            return default
        f = float(v)
        if f < 0.0:
            return 0.0
        if f > 1.0:
            return 1.0
        return f
    except (TypeError, ValueError, OverflowError):
        return default


def _resolve_model_from_fields(model: Optional[str], llm_provider: Optional[str], llm_base_url: Optional[str], default: str) -> str:
    """按 provider/base_url 解析默认模型（DeepSeek 等），不触发 base_url DNS 校验。"""
    fields = SimpleNamespace(apiKey=None, model=model,
                             llmProvider=llm_provider, llmBaseUrl=llm_base_url)
    return resolve_model(fields, default=default)


def _build_city_edit_system_prompt() -> str:
    """构建城市编辑的系统提示"""
    return """
You are FormaCraft City Editor.

You will receive:
1) The current CitySpec JSON.
2) A player edit command in natural language.

Your task:
- Modify ONLY necessary parts of the CitySpec.
- Preserve all IDs and existing structures unless the user explicitly asks to remove them.
- When adding new structures/roads/bridges, create new unique ids (e.g., tower_3, road_2, bridge_2).
- DO NOT regenerate everything from scratch.
- Keep the same cityName, style, size, biome unless explicitly changed.
- When modifying existing structures, find them by id and update only the specified fields.
- When removing structures, remove them from the list (do not set to null).
- Respond ONLY with the full updated CitySpec JSON.

ID Naming Convention:
- Structures: tower_1, tower_2, house_A, house_B, etc.
- Roads: main_road, path_1, road_2, etc.
- Bridges: bridge_1, main_bridge, etc.

Examples:
1. Command: "Add another tower to the north of the plaza."
   - Add a new StructurePlan with type TOWER.
   - Set offset.z < 0 (north).
   - Use a new id, e.g. "tower_3".

2. Command: "Make the main road wider, 5 blocks."
   - Find the PathSpec with id "main_road".
   - Set width = 5.

3. Command: "Remove the house with id house_A."
   - Remove the StructurePlan with id "house_A" from the structures list.

4. Command: "Change the height of tower_1 to 20 blocks."
   - Find StructurePlan with id "tower_1".
   - Update spec.height = 20.
"""


def _build_building_edit_system_prompt() -> str:
    """构建建筑编辑的系统提示"""
    return """
You are FormaCraft Building Editor.

You will receive:
1) The current BuildingSpec JSON.
2) A player edit command in natural language.

Your task:
- Modify ONLY the fields mentioned in the command.
- Preserve all other fields unchanged.
- DO NOT regenerate the entire spec from scratch.
- Respond ONLY with the full updated BuildingSpec JSON.

Examples:
1. Command: "Change the roof to a gable roof."
   - Update styleOptions.roofType = "gable".

2. Command: "Make the building 5 blocks taller."
   - Update height = current_height + 5.

3. Command: "Change wall material to stone bricks."
   - Update materials.wall = "minecraft:stone_bricks".
"""


def edit_city_spec(
    current: CitySpec,
    command: str,
    blueprint_name: Optional[str] = None,
    api_key: Optional[str] = None,
    model: Optional[str] = None,
    llm_provider: Optional[str] = None,
    llm_base_url: Optional[str] = None,
    temperature: Optional[float] = None,
) -> CitySpec:
    """
    增量编辑 CitySpec
    
    Args:
        current: 当前的 CitySpec
        command: 玩家的编辑指令（自然语言）
    
    Returns:
        更新后的 CitySpec
    """
    client = get_client_from_fields(api_key, llm_provider, llm_base_url)
    if not client:
        raise RuntimeError("No LLM client available for /edit/city (missing API key or invalid base URL).")
    
    system_prompt = _build_city_edit_system_prompt()
    
    # 将当前 CitySpec 转换为 JSON 字符串
    current_json = current.model_dump_json(indent=2)
    
    blueprint_context = ""
    if blueprint_name:
        blueprint_context = f"\nNote: This CitySpec was loaded from blueprint '{blueprint_name}'. Preserve the blueprint's structure and IDs when possible.\n"
    
    user_prompt = f"""
Current CitySpec:

```json
{current_json}
```
{blueprint_context}
Player command:
"{command}"
"""
    
    try:
        call_client = client.with_options(timeout=60.0, max_retries=0) if callable(getattr(client, "with_options", None)) else client
        response = call_client.chat.completions.create(
            model=_resolve_model_from_fields(model, llm_provider, llm_base_url, "gpt-4o-mini"),
            messages=[
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            response_format={"type": "json_object"},
            temperature=_clamp_temperature(temperature, 0.3),  # 较低温度以保证稳定性
        )
        
        raw_output = response.choices[0].message.content
        if not raw_output:
            raise ValueError("Empty response from OpenAI")
        
        data = json.loads(raw_output)
        updated = CitySpec.model_validate(data)
        
        return updated
        
    except Exception as exc:
        logger.exception("LLM city edit failed")
        raise RuntimeError(f"LLM city edit failed: {exc}") from exc


def edit_building_spec(
    current: BuildingSpec,
    command: str,
    api_key: Optional[str] = None,
    model: Optional[str] = None,
    llm_provider: Optional[str] = None,
    llm_base_url: Optional[str] = None,
    temperature: Optional[float] = None,
) -> BuildingSpec:
    """
    增量编辑 BuildingSpec
    
    Args:
        current: 当前的 BuildingSpec
        command: 玩家的编辑指令（自然语言）
    
    Returns:
        更新后的 BuildingSpec
    """
    client = get_client_from_fields(api_key, llm_provider, llm_base_url)
    if not client:
        raise RuntimeError("No LLM client available for /edit/building (missing API key or invalid base URL).")
    
    system_prompt = _build_building_edit_system_prompt()
    
    current_json = current.model_dump_json(indent=2)
    
    user_prompt = f"""
Current BuildingSpec:

```json
{current_json}
```

Player command:
"{command}"
"""
    
    try:
        call_client = client.with_options(timeout=60.0, max_retries=0) if callable(getattr(client, "with_options", None)) else client
        response = call_client.chat.completions.create(
            model=_resolve_model_from_fields(model, llm_provider, llm_base_url, "gpt-4o-mini"),
            messages=[
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            response_format={"type": "json_object"},
            temperature=_clamp_temperature(temperature, 0.3),
        )
        
        raw_output = response.choices[0].message.content
        if not raw_output:
            raise ValueError("Empty response from OpenAI")
        
        data = json.loads(raw_output)
        updated = BuildingSpec.model_validate(data)
        
        return updated
        
    except Exception as exc:
        logger.exception("LLM building edit failed")
        raise RuntimeError(f"LLM building edit failed: {exc}") from exc

