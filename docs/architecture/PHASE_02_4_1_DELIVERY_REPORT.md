# Phase 02.4.1 — Roof Geometry Foundation (delivery report)

**Status:** implementation complete — **stop before Phase 02.4.2**  
**Date:** 2026-11-29  
**Baseline:** `1d683cbb` (entry) / working tree closeout

## Design authority

| Concern | Owner | Classification |
|---------|-------|----------------|
| Roof type / pitch / openings / sky policy | USER/AI | Design authority |
| TopCells extraction, voxelization, void clip | Java | GEOMETRY / HARD_CONSTRAINT |
| Patch semantic dual-index + plan-space shift | Java | GEOMETRY (wire format unchanged) |
| FinalSpatialValidator → `Space.evaluate` | Java | HARD_CONSTRAINT |
| CLEAR requested vs authorized conflict | Java | HARD_CONSTRAINT |
| No new keyword routers / Golden Digest / parallel compiler | — | anti-rebound |

## 1. Task A — Geometry consumer readiness gate

| Item | Result |
|------|--------|
| A1 Semantic authority | `PatchSemanticIndex` stages component-local roles; EmitPass uses `roleForCurrentWrite` (never prior ownership); final `Ownership` snapshot after commit; MassMain no longer queries plan-space voids pre-shift |
| A2 Final authority | `FinalSpatialValidator` calls `Space.evaluate(writerId, hostId, role, op)` |
| A3 CLEAR contract | `requestedClearCells` / `authorizedClearCells`; `E_PROTECTED_CLEAR_CONFLICT`; CLEAR REMOVE after occupancy + ownership |
| A4 Budget / junction | Footprint-band pre-budget; slot-local boxes; re-read components per pair; plan-space `sharedFloorY`; REMOVE consumes `JunctionGrantIndex.CARVE` |
| A5 G fixtures | G05/G08/G10–G12/G14 hardened; G17/G18 vertical/open-passage deferred to **02.5** |

## 2. Task B — Existing roof audit (call chain)

Primary LlmPlan path:

1. `ComponentPlanCompiler` → satellites / explicit `ROOF`
2. `FlatRoofAttachmentRepair` / `FlatRoofCoverageValidator` / `FlatRoofRepairGuard`
3. `ComponentEmitPass` → `RoofGenerator` (+ `RoofTypeKind` / `RoofPitchGeometry` / `StyleRoofGeometry` / footprint mask)
4. Audits: `RoofShapeAudit`, `RoofSeamAudit`, `RoofSurfaceContinuityAudit`
5. Legacy: `HouseRoofGenerator`, `ChineseHallRoofGenerator`, boolean `RoofPlateGenerator` / `RoofRidgeGeneratorV3`

**Reuse:** `RoofGenerator` + catalog/pitch for foundation types.  
**New:** `RoofExposedSurface`, `RoofGeometryContract`, `RoofHostBinding`, `RoofVoxelQuality` — no parallel RoofSpec DTO.

## 3. Roof generation authority call chain

```
BuildingGeometryContext (frozen domain)
  → RoofExposedSurface.TopCells(y)=Dy\D{y+1}
  → DesignUse (terrace vs main) — USER/AI
  → RoofGeometryContract.resolve(ROOF params)
  → RoofGenerator voxelize
  → ProtectedVoidIndex / RoofHostBinding omit OPEN_TO_SKY
  → FinalSpatialValidator
```

## 4. Exposed top surface contract

`TopCells(y) = footprintAt(y) \ footprintAt(y+1)`; connected regions keep host id, elevation, outer boundary, inner holes, protected opening space ids. Design use defaults to `UNASSIGNED` (never auto-roof terraces).

## 5. Foundation type support matrix

| Type | Status |
|------|--------|
| Flat / Shed / Gable / Hip / Pyramid / Gambrel|Mansard | Foundation set — rectilinear preferred; irregular → `E_ROOF_FOOTPRINT_UNSUPPORTED` (flat exempt) |
| Xieshan / Wudian / multi-ridge | Deferred to 02.4.3+ (`E_ROOF_TYPE_UNSUPPORTED`) |

## 6. RF01–RF18

`RoofGeometryFoundation0241Test` — PASS (unit extract + CPC samples).

## 7. Voxel quality

`RoofVoxelQuality.inspect` — floating/hole/symmetry/material-role diagnostics for fixtures (RF07).

## 8. Performance baseline

| Counter | Source |
|---------|--------|
| domain resolve / CSG compose | `BuildingGeometryContext.Stats` |
| protect queries / snapshot creates | `ProtectedVoidIndex.Stats` |
| roof surface extractions / region count | `RoofExposedSurface.Stats` |

Rule: roof extract uses cached domain — no full re-compose of frozen geometry.

## 9. CI / tests run this closeout

| Suite | Result |
|-------|--------|
| `RoofGeometryFoundation0241Test` | PASS |
| `IntegratedBuildingGeometry0235Test` | PASS (with A5 harden) |
| `RoofReadiness0235Test` | PASS |
| Void / Junction / FlatRoof filters + 0235 negatives | PASS |
| Full `eval.ci_gate --quick` | Not re-blocked in this session (remote CI was green at baseline; local pydantic env may vary) |

## 10. Capability boundaries → later phases

- 02.4.2: roof junctions, valleys, hips between masses  
- 02.4.3: traditional multi-ridge roofs  
- 02.4.4: dormers / complex openings  
- 02.5: G17 vertical stack, G18 open_connection compounds  

**Verdict:** PASS — stop for Phase 02.4.2.
