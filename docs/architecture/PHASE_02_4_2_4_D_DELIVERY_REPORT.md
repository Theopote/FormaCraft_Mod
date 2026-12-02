# Phase 02.4.2.4-D.1 — Unified Courtyard Roof Geometry

**Status:** Conditional PASS — ready for joint acceptance (full CI not fully re-run)  
**Baseline:** `6a1d0d2` (C.1 hotfix)  
**Classification:** GEOMETRY / HARD_CONSTRAINT (no design-authority substitution)

## Intent

Keep courtyard roof body, slopes, ridge, and inner/outer eaves as **one RoofGenerator height-field output**, constrained by Courtyard domain/capability. Do **not** re-open ungated `extendFromExistingRoof`.

## Delivered

| Task | Result |
|---|---|
| D0 Protection gate | Per-region/elev `constrainExistingRoof`; capability hard denies; rim vs OPEN_TO_SKY core; 3D foreign; per-band auto-cap; `matchBand` keeps sky ownership across Y drift |
| D1 Single authority | Reused RoofGenerator / RoofFoundationEmitSupport / Courtyard*; CourtyardEaveEmit = constrain/probe only |
| D2 Rectangular courtyard | `CourtyardRectangularRoofGeometry` detects rect outer + rect hole |
| D3 Height field | Annular `min(distOuter, distInner)` in hip + gable |
| D4 Eaves as roof geometry | Roof overhang (incl. 0) + constrain; no ungated extend |
| D5 Shared txn | Constrain before PatchOccupancyIndex; clipped OPEN_TO_SKY registered as authorized openings for FlatRoofCoverageValidator |
| D6 Scope | No-op without courtyard cache; solid/L/tower regressions via CD15 |
| D7 CD gates | CD01–15 (core + stepped/foreign/corners/historical) |
| D8 Sample | `docs/architecture/samples/phase_02_4_2_4_d/exports/sampleA_rect_courtyard_pitched.txt` |
| D9 Full CI | Design-authority + entrypoints OK; ComplexBuildRetest targeted re-check; full gradle/Python/Golden optional follow-up |

## Hotfix during D.1

Sky clip without opening authority caused `E_FLAT_ROOF_COVERAGE` on `oct19_crash_1` (`hg_shrine_roof`, missing≈808). **Fixed:** `applyCourtyardEaveGate` indexes band sky∖cover into `authorizedRoofOpeningsByOwner`.

## Design authority

| Finding | Class |
|---|---|
| Annular height for rect courtyard | GEOMETRY |
| Production constrain-only + sky opening authority | HARD_CONSTRAINT |
| No typology/preset/keyword router | — |

## Tests

| Suite | Result |
|---|---|
| `CourtyardRectangularRoofGeometryTest` | PASS |
| `CourtyardRoof02424DTest` (CD01–15) | PASS |
| `CourtyardRoof02424AB/C/C1` | PASS |
| `scripts/check_design_authority_invariants.py` | PASS |
| `scripts/check_generation_entrypoints.py` | PASS |
| ComplexBuildRetest / oct19_crash_1 | Targeted fix verified |

## Non-goals

Level-3 multi-roof composition; arbitrary polygon / curved traditional roofs; ungated eave extend.
