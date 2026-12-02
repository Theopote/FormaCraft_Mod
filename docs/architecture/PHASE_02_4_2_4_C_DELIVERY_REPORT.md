# Phase 02.4.2.4-C Delivery Report

**Courtyard Boundary Correctness & Inner/Outer Eave Execution**

Baseline: `1c328d445a64918997f16ecd31d0c198a0068899`  
Scope: C0–C10 — fix geometric evidence; first-batch eave capability + candidate emit (no Level-3 / curved / complex courtyard junctions).

## Capability matrix

| Area | Status |
|---|---|
| Exposed roof domain (`RoofExposedSurface` bands) | **Supported (analysis)** |
| Plan-space coordinate contract + host-filtered voids | **Supported (analysis)** |
| Void policy (`COVERED_ATRIUM` ∉ OPEN_TO_SKY) | **Supported (analysis)** |
| Directed boundary rings / turn-based corners | **Supported (analysis)** |
| Eave capability (foreign host, OPEN_TO_SKY, narrow cap, overhang) | **Supported (gate)** |
| Eave candidate emit + occupancy simulate | **Supported (helper)** |
| Automatic production eave PLACE commit | **Not fully authorized** — candidates recorded in audit; commit path remains gated |
| JunctionGrantIndex / sameSlotRoofJoin expand | **Frozen / unchanged** |
| Multi-slope courtyard corner junctions | **Not supported** |
| Level-3 multi-roof / curved intersection | **Frozen** |

## P0 fixes

| ID | Fix |
|---|---|
| P0-01 | Cover/voids from per-band exposed tops; not all-storey XZ union |
| P0-02 | `analyze(mass, voids, slotMap)` → plan-space via `originPlan`; host-filter voids |
| P0-03 | Explicit `skyPolicy` wins; `COVERED_*` removed from `openToSky` |
| P0-04 | Corners from directed-edge turns; straight edges never CONCAVE |
| P0-05 | Ordered directed rings; thin courtyard keeps independent inner/outer rings |

## Modules

| Module | Role |
|---|---|
| `CourtyardRoofDomain` | Exposed bands, plan-space, void policy, budgets |
| `CourtyardRoofBoundary` | `DirectedEdge` rings, segments, turn corners |
| `CourtyardEaveCapability` | Real overhang + foreign + OPEN_TO_SKY + auto-cap |
| `CourtyardEaveEmit` | Candidate PLACE + simulateAccept refuse |
| `CourtyardRoofAudit` | Compile evidence incl. eave candidate counts / rings |

## Tests

- `CourtyardRoof02424ABTest` — CY01–16 strengthened (CY07 CSG, CY08 COVERED, CY11 rings, Task F audit export)
- `CourtyardRoof02424CTest` — CE01–CE17

## Samples

| Sample | Notes |
|---|---|
| A rectangular courtyard | Retained; audit-sourced export |
| B L open recess | Renamed (`sampleB_l_open_recess`) |
| B2 U open recess | Added (`sampleB2_u_open_recess`) |
| C dual courtyard | Retained |

Exports: `docs/architecture/samples/phase_02_4_2_4_ab/exports/` and `build/reports/phase_02_4_2_4_c/samples/`.

## Design authority

| Finding | Classification |
|---|---|
| Exposed-domain / directed edges / eave probes | GEOMETRY |
| OPEN_TO_SKY / foreign / budget incomplete | HARD_CONSTRAINT |
| No courtyard style/preset routers | — |

No keyword building routers; no mass mutation to fit roofs; Kind ≠ write grant.

## Verification

| Gate | Result |
|---|---|
| `CourtyardRoof02424ABTest` + `CourtyardRoof02424CTest` + `RoofDifferentHeight02423EExecTest` | **PASS** |
| `check_dead_code.py` | **PASS** |
| `check_design_authority_invariants.py` | **PASS** |
| `check_generation_entrypoints.py` | **PASS** |
| Full `gradle build` / Python pytest / `eval.ci_gate` | Not re-run end-to-end in this closeout; focused + architecture scripts above |

## Explicit non-goals / next

- No complex courtyard multi-slope junctions  
- No Level-3 composition  
- Production auto-commit of eave PLACE still limited — audit candidates first  

**Ready to request:** Phase 02.4.2.4-D — Courtyard Roof Slopes & Corner Junctions.
