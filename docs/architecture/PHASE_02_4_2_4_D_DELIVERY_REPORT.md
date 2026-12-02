# Phase 02.4.2.4-D — Unified Courtyard Roof Geometry

**Status:** Courtyard feature expansion frozen; current integration evidence is maintained in [Phase 02.4.2.5-A](PHASE_02_4_2_5_A_DELIVERY_REPORT.md). Historical results below do not replace that gate.
**Baseline:** D.1 `6a1d0d2` / opening-auth `10bba33`; D.2 geometry `e32209e6` + setback/NPE `c58f58b8`/`278d627f`/`f98d8f15`
**Classification:** GEOMETRY / HARD_CONSTRAINT (no design-authority substitution)

## Intent

Keep courtyard roof body, slopes, ridge, and inner/outer eaves as **one RoofGenerator height-field output**, constrained by Courtyard domain/capability. Do **not** re-open ungated `extendFromExistingRoof`. Close courtyard special without Level-3 / arbitrary polygons.

## D.1 Delivered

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
| D9 Full CI | Design-authority + entrypoints OK; ComplexBuildRetest targeted re-check; full Java/Python/Golden gates are mandatory in the successor integration report |

## D.2 Final Gate progress

| Task | Result |
|---|---|
| P0-01 Chebyshev dInner | `max(dx,dz)` — no diagonal false valleys |
| P0-02 Local ridge / hip | `SurfaceRole` + `localRunCap`; ridge/hip solid BlockState |
| Eave-domain / omit belt | Region-local `RoofHostBinding.skyCoreOnly`; explicit sky protection always wins; no cached allowedBelt bypass (02.4.2.5-A) |
| Opening authority | Generation BindResult omit evidence; exact roof-scoped attachment authorization (02.4.2.5-A) |
| Setback ≠ sky | `CourtyardRoofDomain.scrubSetbackHoles` — higher-band cover scrubbed from lower yard before geometric OPEN (ziggurat/oct19) |
| CD03 / CD11 / CD16 | Inner eaves kept; annular corners; setback unit |
| ComplexBuildRetest | PASS after NPE + setback scrub (`oct19_crash_1` patches≈39k, openSky=0, no gap) |
| Sample evidence | Complete final folded production data and actual-writer plots in `samples/phase_02_4_2_5_a/` |

## Hotfixes

1. Sky clip without opening authority → `E_FLAT_ROOF_COVERAGE` on `oct19_crash_1`. **Fixed:** authorize band sky∖cover.
2. `regionId == null` → NPE in `applyCourtyardEaveGate`. **Fixed:** empty-string fallback.
3. Stepped terraces misclassified as OPEN_TO_SKY → `constrainExistingRoof` stripped attachments → `E_ROOF_FLOATING`. **Fixed:** `scrubSetbackHoles`.

## Design authority

| Finding | Class |
|---|---|
| Annular height for rect courtyard | GEOMETRY |
| Production constrain-only + sky opening authority | HARD_CONSTRAINT |
| Setback occupancy scrub (higher cover) | GEOMETRY |
| No typology/preset/keyword router | — |

## Tests

| Suite | Result |
|---|---|
| `CourtyardRectangularRoofGeometryTest` | PASS |
| `CourtyardRoof02424DTest` (CD01–16) | PASS |
| `ComplexBuildRetest` | PASS |
| `scripts/check_design_authority_invariants.py` | (prior PASS; re-run with full CI) |
| `scripts/check_generation_entrypoints.py` | (prior PASS; re-run with full CI) |

## Non-goals

Level-3 multi-roof composition; arbitrary polygon / curved traditional roofs; ungated eave extend.
