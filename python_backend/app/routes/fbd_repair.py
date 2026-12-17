from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, ConfigDict, Field
from ..models.request_adapter import FormaRequestAdapter
from ..services.fbd_repair import propose_fbd_repair
from ..services.flat_roof_repair import propose_flat_roof_repair
from ..services.hall_review import HallDiagnostic, choose_hall_repair

router = APIRouter()


class RepairRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    request: FormaRequestAdapter
    plan: dict
    diagnostic: dict
    round: int = Field(ge=1, le=2)


@router.post('/components/flat-roof/repair')
def repair_flat_roof(body: RepairRequest) -> dict:
    try:
        if body.round != 1:
            raise ValueError("Only one proposal is allowed")
        return propose_flat_roof_repair(body.request.to_build_request(), body.plan, body.diagnostic)
    except ValueError:
        raise HTTPException(status_code=422, detail='Flat roof repair proposal rejected')
    except Exception:
        raise HTTPException(status_code=502, detail='Flat roof repair provider unavailable')


@router.post('/fbd/repair')
def repair_fbd(body: RepairRequest) -> dict:
    """A proposal only; Java applies its patch guard and revalidates before preview."""
    try:
        return propose_fbd_repair(body.request.to_build_request(), body.plan, body.diagnostic, body.round)
    except ValueError:
        raise HTTPException(status_code=422, detail='FBD repair proposal rejected; original program retained')
    except Exception:
        # Provider exceptions can embed URLs or credentials; never echo them to callers.
        raise HTTPException(status_code=502, detail='FBD repair provider unavailable; original program retained')


class HallReviewRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    request: FormaRequestAdapter
    diagnostic: HallDiagnostic


@router.post('/components/hall/review')
def review_hall(body: HallReviewRequest) -> dict:
    try:
        return choose_hall_repair(body.request.to_build_request(), body.diagnostic)
    except ValueError:
        raise HTTPException(status_code=422, detail='Hall review rejected')
    except Exception:
        raise HTTPException(status_code=502, detail='Hall review provider unavailable')
