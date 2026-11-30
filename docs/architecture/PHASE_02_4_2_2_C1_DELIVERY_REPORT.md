# Phase 02.4.2.2-C.1 — Roof Composition Correctness & Safety

**Status:** C.1 implemented; **Final Execution Gate closed** — see `PHASE_02_4_2_2_FINAL_DELIVERY_REPORT.md`. Stop before 02.4.2.3.  
**Date:** 2026-11-30 (C.1); Final Gate 2026-12-01  
**Baseline:** `801074f` (Phase C); Final Gate plan baseline `48c52c6`

## Design authority

| Decision | Owner | Classification |
|----------|-------|----------------|
| Junction intent / peer edges | USER/AI | Design authority — Java must not auto-authorize A–C from A–B + B–C |
| Topology L/T/CROSS | Java from footprints/surfaces | GEOMETRY (label for quality/report; not a template swap) |
| Trim / valley voxels / occupancy | Java | GEOMETRY + HARD_CONSTRAINT |
| Roof type / pitch / materials | USER/AI | Unchanged; unsupported → `UNSUPPORTED` / `REJECTED`, not silent HOUSE/CROSS |

No parallel `RoofGenerator`. Native L-hip / L-mansard / CrossGable retained. No `DESIGN_OVERRIDE`.

## P0 closures

| ID | Defect | Fix |
|----|--------|-----|
| P0-01 | `ridgesOrthogonal` always true | Require ≥1 opposing ridge axis (`sawOpposite`) |
| P0-02 | Topology from member count / intent | Geometry L/T/CROSS from footprints (+ surface AABB post-emit) |
| P0-03 | All-pairs / A–C intent diffusion | Verified edges only; `verifyEdgesAmong` / compose loop edge-scoped |
| P0-04 | Column-wide thickness wipe | Role-aware thickness-preserving trim (`trimGroupRoleAware`) |
| P0-05 | `withPatchOverwrite` on composition | Removed; `JunctionGrantIndex` cell/op grants + same-slot roof/opening join |
| P0-06 | Non-atomic multi-writer | `beginBatch` / `validateInBatch` / `commitBatch` / `abandonBatch` + exclusive first-claimer |

## Pipeline

```
Verified junction edges
  → eligibility (rect gable, ortho ridges when needed, same slot)
  → ordered curves + per-segment JoinClass
  → role-aware thickness-preserving trim
  → BlockState-aware junction voxels
  → edge-scoped JunctionGrantIndex grants
  → shared occupancy simulation
  → COMPOSED commit  |  abandon → FALLBACK_RAW / REJECTED
```

## Outcomes

Explicit `RoofCompositionPlanner.Outcome`: `COMPOSED | INDEPENDENT | UNSUPPORTED | FALLBACK_RAW | REJECTED`.  
`RoofCompositionAudit` records flush outcomes for tests (L/T/CROSS production assert `COMPOSED`).

## Evidence

| Suite | Result |
|-------|--------|
| `RoofJunctionExecution02422CTest` (RV01–RV22) | PASS — L/T assert COMPOSED; CROSS authored geometry CROSS + production COMPOSED |
| `RoofCompositionCorrectness02422C1Test` (RC01–RC22 + production bars) | PASS |
| `RoofSurfaceIntersection02422Test` (RS) | PASS |
| `ComplexBuildRetest` (incl. oct18_4) | PASS |
| Full `./gradlew test` | PASS on composition-related + ComplexBuild; one intermittent `CommunityGameProtocolTest` storage flake (passes in isolation, unrelated to roof composition) |
| `scripts/check_architecture.py` | PASS |
| `scripts/check_design_authority_invariants.py` | PASS |
| Python `tests/test_pr_b_ci_gates.py` | PASS (3) |

### Notable GEOMETRY fixes beyond the task book

- Host-bound roof may reseal same-slot ENTRANCE/OPENING crown cells (auto-satellites) without component-wide overwrite.
- Authored junction peers may reseal each other in-slot.
- Host-region mask inject must not expand a smaller authored rectangular roof to the full host AABB (preserves CROSS arms).
- Compose prefers surface footprints for topology when host-bind rewrote component AABB.

## Known bounds (carry to 02.4.2.3)

- High/low abutment, multi-eave traditional, non-ortho angles: out of scope.
- Cone/dome joins: out of scope.
- Host-bind can still collapse emit footprints toward COINCIDENT; Final Gate recovers CROSS via CROSS_GABLE + ortho ridges when authored arms were valid (see FINAL report).

## Design-authority audit

| Finding | Classification | Notes |
|---------|----------------|-------|
| Edge-scoped grants / no `withPatchOverwrite` | HARD_CONSTRAINT | Occupancy protection restored |
| Topology / trim / voxels | GEOMETRY | No style/template substitution |
| Parallel ridges / irregular gable refuse | GEOMETRY gate | `capability_gap` / non-executable — not HOUSE fallback |
| Keyword building routers | — | None added |

**Verdict:** PASS (no DESIGN_OVERRIDE).

## Next

Request Phase **02.4.2.3** high/low abutment when ready.
