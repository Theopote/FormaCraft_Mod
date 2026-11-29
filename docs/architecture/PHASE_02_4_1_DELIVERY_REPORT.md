# Phase 02.4.1 — Roof Geometry Foundation + Hardening (delivery report)

**Status:** Conditionally complete — remaining foundation P0s closed as Phase 02.4.2.1 Task A entry gate (see `PHASE_02_4_2_1_DELIVERY_REPORT.md`)  
**Date:** 2026-11-29  
**Baseline:** `d4bdc06` + 02.4.2.1 Task A fixes

## Design authority

| Concern | Owner | Classification |
|---------|-------|----------------|
| Roof type / pitch / openings / sky policy | USER/AI | Design authority |
| TopCells extraction, voxelization, void clip | Java | GEOMETRY / HARD_CONSTRAINT |
| Bind+Contract before GenerationHub; pose inject | Java | GEOMETRY (preserve FlatRoof / slot Y) |
| Patch semantic dual-index + plan-space shift | Java | GEOMETRY (wire format unchanged) |
| FinalSpatialValidator → `Space.evaluate` | Java | HARD_CONSTRAINT |
| CLEAR requested vs authorized conflict | Java | HARD_CONSTRAINT |
| No new keyword routers / Golden Digest / parallel compiler | — | anti-rebound |
| No `RequestIntentInjector` / `building_contract.py` growth | — | anti-rebound |

## Hardening Tasks A–I (summary)

| Task | Result |
|------|--------|
| A pack2 Region cells | `RoofExposedSurface` cells/boundary/holes = pack2; `toPlanKey` at void/PLACE boundaries |
| B bind before generate | `RoofFoundationEmitSupport.bindBeforeGenerate` → contract → inject → GenerationHub |
| C stable regions | `stableRegionId` + explicit `roof_region_id`; freeze per host via `HOST_TOPS` cache |
| D sky policy | Exact OPEN_TO_SKY omit (XZ projection); ATRIUM ≠ auto open |
| E type×outline | Matrix allows L for foundation types; unified ridge; 4-way shed; L-hip/hex preserved |
| F quality | Host-attached floating, projection holes, typed symmetry, semantic materials |
| G residuals | Slot-local `roleForCurrentWrite`; postprocess ownership refresh; SKIP_SLABS wallOmit |
| H RF01–RF18 | `RoofGeometryFoundation0241Test` strict asserts (no nonEmpty-only roof checks) |
| I delivery | This report + regression evidence below |

### Inject pose contract (closeout fix)

- Authored / `FlatRoofAttachmentRepair` Y is **slot-adjusted**; domain `attachBaseY()` is **host-local**.
- `injectParams` preserves existing `relativePosition.y()` (and realigned XZ); does not treat auto-written `roof_region_id` as an explicit mask trigger.
- Regression caught by `StackedTowerFullCompileEnvelopeTest` / `SteppedRoofAttachmentTest` (expected plan Y vs domain-local clobber).

### L-hip mask inject (CI quality gate)

- `roof_region_mask` only for `OutlineClass.IRREGULAR` or authored `roof_region_id`.
- `L_SHAPE` must not use `ResolvedFootprint.fromExplicitMask` (wipes `PlanPattern.L_SHAPE` → loses tiled valley).
- Classification: GEOMETRY (preserve existing L-hip executor), not DESIGN_OVERRIDE.
- Gate: `P2RoofGeometryTest.hostedHipInheritsTheLCutAndPreservesItsTiledValley`.

### Flat roof bind skip (CI java gate)

- `roof_type=flat` → `bindBeforeGenerate` **skip** (no TopCells pose/mask inject).
- Owner remains FlatRoofAttachmentRepair / CoverageValidator / RepairGuard.
- Classification: GEOMETRY (avoid DESIGN_OVERRIDE of multi-part flat seating).
- Gate: `Oct19ReplayTest` / `Oct20RetryReplayTest` / `ComplexBuildRetest` (`E_FLAT_ROOF_HOST_COVERAGE`).

### G11 stair fixture

- `STAIR_SYSTEM` `from`/`to` are component-local to `relativePosition` (same contract as `ExteriorCirculationValidatorTest`).
- Fixture corrected to avoid host-absolute double offset so treads land in the RESERVE shaft.

## Roof generation authority call chain

```
BuildingGeometryContext (frozen domain)
  → RoofExposedSurface.TopCells(y)=Dy\D{y+1}  (pack2 cells)
  → DesignUse (terrace vs main) — USER/AI
  → RoofGeometryContract.resolve(ROOF params)
  → RoofFoundationEmitSupport.bind + inject (preserve slot Y / realigned XZ)
  → RoofGenerator voxelize
  → ProtectedVoidIndex / RoofHostBinding omit OPEN_TO_SKY
  → FinalSpatialValidator
```

## Foundation type support matrix

| Type | Status |
|------|--------|
| Flat / Shed / Gable / Hip / Pyramid / Gambrel\|Mansard | Foundation set — rectilinear preferred; L allowed; irregular → `E_ROOF_FOOTPRINT_UNSUPPORTED` (flat exempt) |
| Xieshan / Wudian / multi-ridge | Deferred to 02.4.3+ (`E_ROOF_TYPE_UNSUPPORTED`) |

## Performance baselines (numeric counters)

| Counter | Source | Closeout evidence |
|---------|--------|-------------------|
| domain resolve / CSG compose | `BuildingGeometryContext.Stats` | roof extract uses cached domain — no full re-compose |
| protect queries / snapshot creates | `ProtectedVoidIndex.Stats` | `protectQueryDoesNotSnapshotPerCell`: ≥500 queries, **0** extra snapshots; +1 on explicit `snapshot()` |
| roof surface extractions / region count | `RoofExposedSurface.Stats` | ThreadLocal counters; extract increments per host top pass |

Rule: roof extract uses cached domain — no full re-compose of frozen geometry.

## CI / tests run this closeout

| Suite | Result |
|-------|--------|
| `RoofGeometryFoundation0241Test` | PASS |
| `IntegratedBuildingGeometry0235Test` (incl. g11) | PASS |
| `StackedTowerFullCompileEnvelopeTest` | PASS |
| `SteppedRoofAttachmentTest` | PASS |
| `Live0058RegressionTest` / `Live1027RegressionTest` | PASS |
| Compiler `*Roof*` / `*Void*` / `*Junction*` batch | PASS |
| Full `eval.ci_gate --quick` | Diversity gates PASS; blocked locally on `ModuleNotFoundError: pydantic` in assembly_repair step (env) |

## Capability boundaries → later phases

- 02.4.2: roof junctions, valleys, hips between masses  
- 02.4.3: traditional multi-ridge roofs  
- 02.4.4: dormers / complex openings  
- 02.5: G17 vertical stack compounds (as previously deferred), G18 open_connection compounds  

**Verdict:** PASS — stop for Phase 02.4.2.
