# Phase 02.4.2.4-C / C.1 Delivery Report

**Courtyard Boundary Correctness & Production Eave Execution Gate**

Baseline C: `e1826bb2e40d0ea32bffa83814f49dc87e7e4df6`  
Scope C.1: Production Eave Execution Gate — per-region authority, deterministic void policy, remaining-open auto-cap, space≠corner, roof-reuse emit, O(n) host cache. No Level-3 / curved / complex courtyard slope junctions.

## Capability matrix

| Area | Status |
|---|---|
| Exposed roof domain (`RoofExposedSurface` bands) | **Supported** |
| Per-region `CoverBand` courtyard/recess/sky/covered | **Supported (C.1)** |
| Plan-space coordinate contract + host-filtered voids | **Supported** |
| Deterministic void policy (OPEN wins; Y-scoped; conflict → deny) | **Supported (C.1)** |
| Directed boundary rings; `CornerKind` independent of space type | **Supported (C.1)** |
| Eave capability: remaining-open auto-cap; overhang≥0; elev foreign | **Supported (C.1)** |
| Roof-reuse constrain (`CourtyardEaveEmit.constrainExistingRoof`) | **Supported (C.1)** — holes only, never clip cover |
| Production ungated `extendFromExistingRoof` | **Disabled** — caused ROOF→MASS `E_PATCH_CONFLICT` / skywell seals; extend must use occupancy batch sim |
| Production path via `ComponentEmitPass.applyCourtyardEaveGate` | **Constrain-only (C.1 hotfix)** |
| `PatchOccupancyIndex` batch commit of roof PLACE | **Reused (existing)** |
| Standalone oak_slab production authority | **Removed from audit** |
| JunctionGrantIndex / sameSlotRoofJoin expand | **Frozen / unchanged** |
| Multi-slope courtyard corner junctions | **Frozen — Phase D** |
| Level-3 multi-roof / curved intersection | **Frozen** |

## C.1 P0 fixes

| ID | Fix |
|---|---|
| P0-01 | `CoverBand` holds per-elevation yard/recess/sky/covered; no cross-Y `removeAll` |
| P0-02 | OPEN vs COVERED order-independent; OPEN not silently cancelled; conflict → `DENY_POLICY_CONFLICT`; Y-range filter |
| P0-03 | Auto-cap = `O_remaining = O \ E_candidate` empty; adjacency-to-cover removed; overhang=0 supported |
| P0-04 | `CornerKind` separate from `EdgeType`; `mapSpace(adjacentSpace)` for eave rules |
| P0-05 | Host analyze once + `CourtyardRoofAudit` cache; foreign from band elevations |
| P0-06 | Emit constrains/extends real roof patches; audit clear at outermost compile |

## Modules

| Module | Role |
|---|---|
| `CourtyardRoofDomain` | Per-band authority + deterministic void policy |
| `CourtyardRoofBoundary` | Directed edges; stable ring seeds; corner≠space |
| `CourtyardEaveCapability` | Remaining-open gate; elev-aware foreign; overhang=0 |
| `CourtyardEaveEmit` | Constrain/extend roof design; deprecate Map simulate |
| `CourtyardRoofAudit` | Cache + EXECUTED evidence; probe counts (not oak_slab) |
| `ComponentPlanCompiler` | O(n) host analyze; outermost audit clear |
| `ComponentEmitPass` | `applyCourtyardEaveGate` on roof PLACE |

## Production support range (honest)

**Supported now**

- Single-elevation rectangular enclosed courtyard analysis + inner rim probes when remaining open core survives
- Simple U/L exterior recess outer eaves (capability)
- Flat-roof generator patches constrained/extended with roof writer + BlockState
- Narrow courtyard `DENY_AUTO_CAP` when remaining open becomes empty
- Audit on/off does not change construction patches (CG13)

**Not supported / frozen**

- Complex pitched-roof continuous slope eaves as a second generator
- Multi-slope courtyard corner junctions (Phase D)
- Expanding JunctionGrantIndex for courtyard eaves
- Treating helper `simulateAccept` as production acceptance

## Tests

- `CourtyardRoof02424ABTest` — CY01–16
- `CourtyardRoof02424CTest` — CE01–CE17 (CE10/11/12/13 tightened)
- `CourtyardRoof02424C1Test` — CG01–CG13 + Task9 sample export

## Samples (C.1)

| Sample | Notes |
|---|---|
| A rect courtyard + flat roof | Real Roof compile; band/edge/probe/EXECUTED dump |
| B U open + roof | Outer/recess evidence with real Roof |
| C narrow courtyard deny | Capability `DENY_AUTO_CAP` negative |

Exports: `docs/architecture/samples/phase_02_4_2_4_c1/exports/` and `build/reports/phase_02_4_2_4_c1/samples/`.

## Design authority

| Finding | Classification |
|---|---|
| Per-band voids / remaining-open / directed edges | GEOMETRY |
| OPEN_TO_SKY / foreign / policy conflict / incomplete | HARD_CONSTRAINT |
| Roof BlockState/overhang/writer from plan | User/AI design — Java constrains only |
| No courtyard style/preset routers | — |

No keyword building routers; no mass mutation to fit roofs; Kind ≠ write grant.

## Verification

| Gate | Result |
|---|---|
| `CourtyardRoof02424ABTest` + `CTest` + `C1Test` | **PASS** |
| `check_design_authority_invariants.py` | **PASS** |
| `check_generation_entrypoints.py` | **PASS** |
| `check_dead_code.py` | **PASS** |
| Full `gradle build` / Python pytest / Golden | Not re-run end-to-end in this closeout |

## Explicit non-goals / next

- No complex courtyard multi-slope junctions  
- No Level-3 composition  
- Pitched continuous eaves remain roof-generator authority with courtyard clip — not a parallel slab authority  

**Ready to request:** Phase 02.4.2.4-D — Courtyard Roof Slopes & Corner Junctions.
