from fastapi import APIRouter, HTTPException, Request
from typing import Dict, Any

from ..models.edit_request import CityEditRequest, BuildingEditRequest
from ..models.city_spec import CitySpec
from ..models.building_spec import BuildingSpec
from ..services.ai_editor import edit_city_spec, edit_building_spec
from ..services.planning_execution import planning_executor

router = APIRouter()


@router.post("/edit/city", deprecated=True)
async def edit_city_endpoint(request: Request, req: CityEditRequest) -> Dict[str, Any]:
    """
    兼容旧 CitySpec 的整份规格编辑；新增编辑走 /build 的 LlmPlan patch。
    
    接收当前 CitySpec 和编辑指令，返回更新后的 CitySpec
    """
    try:
        current = CitySpec.model_validate(req.currentCitySpec)

        def _work() -> Dict[str, Any]:
            updated = edit_city_spec(
                current,
                req.editCommand,
                api_key=req.apiKey,
                model=req.model,
                llm_provider=req.llmProvider,
                llm_base_url=req.llmBaseUrl,
                temperature=req.temperature,
            )
            return {
                "updatedCitySpec": updated.model_dump(),
                "notes": f"City '{updated.cityName}' updated successfully."
            }

        return await planning_executor.run(request, _work)
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=502, detail=f"Failed to edit city: {str(e)}")


@router.post("/edit/building", deprecated=True)
async def edit_building_endpoint(request: Request, req: BuildingEditRequest) -> Dict[str, Any]:
    """
    兼容旧 BuildingSpec 的整份规格编辑；新增编辑走 /build 的 LlmPlan patch。
    
    接收当前 BuildingSpec 和编辑指令，返回更新后的 BuildingSpec
    """
    try:
        current = BuildingSpec.model_validate(req.currentBuildingSpec)

        def _work() -> Dict[str, Any]:
            updated = edit_building_spec(
                current,
                req.editCommand,
                api_key=req.apiKey,
                model=req.model,
                llm_provider=req.llmProvider,
                llm_base_url=req.llmBaseUrl,
                temperature=req.temperature,
            )
            return {
                "updatedBuildingSpec": updated.model_dump(),
                "notes": f"Building '{updated.type}' updated successfully."
            }

        return await planning_executor.run(request, _work)
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=502, detail=f"Failed to edit building: {str(e)}")

