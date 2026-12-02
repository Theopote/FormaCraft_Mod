# Phase 02.4.2.4-D.1 — Unified Courtyard Roof Geometry

**Status:** In progress (D0–D4 + CD core + D8 sample) — not final joint acceptance  
**Baseline:** `6a1d0d2` (C.1 hotfix)  
**Classification:** GEOMETRY / HARD_CONSTRAINT (no design-authority substitution)

## Intent

Keep courtyard roof body, slopes, ridge, and inner/outer eaves as **one RoofGenerator height-field output**, constrained by Courtyard domain/capability. Do **not** re-open ungated `extendFromExistingRoof`.

## Delivered

| Task | Result |
|---|---|
| D0 Protection gate | Per-region/elev `constrainExistingRoof`; capability hard denies; rim vs OPEN_TO_SKY core; 3D foreign solids; per-band auto-cap bags; no covered global backfill; `matchBand` retains sky ownership across Y drift |
| D1 Single authority | Reused RoofGenerator / RoofFoundationEmitSupport / Courtyard* ; CourtyardEaveEmit remains constrain/probe helper |
| D2 Rectangular courtyard | `CourtyardRectangularRoofGeometry` detects rect outer + rect hole |
| D3 Height field | Annular `min(distOuter, distInner)` wired into hip + gable paths |
| D4 Eaves as roof geometry | Overhang from Roof params (incl. 0); inner/outer via `shouldPlaceRoof` + constrain; no ungated extend |
| D5–D6 | Occupancy still PatchOccupancyIndex; host analysis O(n) cache retained — budgets unchanged |
| D7 CD core | CD01–05, CD09–10, CD12–14 + annular unit; CD06–08/11/15 pending |
| D8 Sample | `docs/architecture/samples/phase_02_4_2_4_d/exports/sampleA_rect_courtyard_pitched.txt` (hip, rise 4..7, sky preserved) |
| D9 Full CI | Not yet re-run end-to-end |

## Design authority

| Finding | Class | Notes |
|---|---|---|
| Annular height when rect courtyard detected | GEOMETRY | Topology-driven rise; preserves roof_type/materials/design_rise |
| Production constrain-only | HARD_CONSTRAINT | Ungated extend stays disabled |
| No new typology/preset/keyword router | — | |

## Tests run

| Suite | Result |
|---|---|
| `CourtyardRectangularRoofGeometryTest` | PASS |
| `CourtyardRoof02424DTest` | PASS |
| `CourtyardRoof02424ABTest` / `CTest` / `C1Test` | PASS |
| `RoofGeneratorGeometryQualityTest` | PASS |
| Full `gradle build` / Python / Golden / ConstraintParity | **Not run this closeout** |

## Non-goals (unchanged)

- Level-3 multi-roof composition  
- Arbitrary polygon / curved traditional roofs  
- Re-enabling ungated eave extend  

## Next before joint acceptance

1. CD06–08, CD11, CD15  
2. Full Java + Python + constraintParity + architecture/design-authority gates  
3. Confirm pitched sample shows distinct inner-slope vs outer-slope BlockStates in export  
