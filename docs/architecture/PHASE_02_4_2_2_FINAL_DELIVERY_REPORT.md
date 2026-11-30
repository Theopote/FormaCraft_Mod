# Phase 02.4.2.2 — Final Execution Gate Delivery

**Status:** Final Gate closed — stop before 02.4.2.3.  
**Date:** 2026-12-01  
**Baseline (plan):** `48c52c6` (C.1). Working tree on top of current HEAD.

## Design authority

| Decision | Owner | Classification |
|----------|-------|----------------|
| Junction intent / peer edges | USER/AI | Design authority — no A–C auto-authorize |
| Trim / grants / occupancy / join class after retention | Java | GEOMETRY + HARD_CONSTRAINT |
| Roof type / pitch / materials | USER/AI | Unchanged; fake COMPOSED banned |
| Authored / resolved / executed topology labels | Java from footprints/surfaces | GEOMETRY (report quality; not a template swap) |

No parallel `RoofGenerator`. No new roof kinds. No `DESIGN_OVERRIDE`. Native L-hip / L-mansard / CrossGable retained.

## Pipeline (Final Gate)

```
VerifiedEdge seam cells
  → per-edge JunctionGrantIndex (snapshot → putOp → restore on abandon)
  → EdgeBand trim (retain winner thickness → cull losers → winner writer identity)
  → JoinClass after retention + 4-adjacent curves
  → BlockState seam voxels (replace allowed)
  → exclusive MemberBatch + shared occupancy txn
  → accepted-only result + per-roof registry refresh
  → COMPOSED only with gates + join/overlap evidence
```

## P0 closures (Final Gate)

| ID | Defect | Fix |
|----|--------|-----|
| P0-01 | Whole-batch grants on every edge; no revoke on abandon | Per-edge `EdgeGrantCells` + EmitPass batch union for that pair only; `JunctionGrantIndex.snapshot`/`restore` on occupancy fail |
| P0-02 | Peer roofs / MASS join bypassed `allowsCell` | `isScopedRoofJoin`: peers require grants; MASS/OPENING need host or same-slot foreign-mass footprint+attach band; mutual junction peers cannot use structural-join bypass |
| P0-03/04 | Pre-merge LWW; union band; `winnerMin-2` | `EdgeBand` trim; per-writer maps until cull; cull under winner max; winner writer identity / exclusive MemberBatch |
| P0-05 | RIDGE unreachable (`n=gA-gB`) | `classifyAtProbe` tangent/normal + opposing-gradient VALLEY; `classifyAfterRetention` / curve relabel post-trim |
| P0-06 | Merge-only / `allowEnvelope=false` still COMPOSED | Envelope gates required; join evidence (or CROSS authorized overlap) required; else UNSUPPORTED |
| Registry/result/audit | Whole-batch refresh; denied PLACE in result; audit clear only at flush | Accepted-patch filter; per-roof owned∪seam refresh; audit clear at compile open + flush |

## FG01–FG12

| ID | Assertion | Suite |
|----|-----------|-------|
| FG01 | Edge grant bounds (no foreign wall / A–C) | `RoofCompositionFinalGate02422Test` |
| FG02 | Grant txn restore on abandon | same |
| FG03 | Peer cannot bypass `allowsCell` | same |
| FG04 | A–B / B–C trim does not cull unauthorized A–C | same |
| FG05–06 | Winner duplicate coords + thickness 2/3 | same |
| FG07 | Valley ≠ ridge | same |
| FG08 | OPEN_TO_SKY soft-omit after seam PLACE | same |
| FG09 | Occupancy/result/registry evidence after COMPOSED | same |
| FG10 | Audit isolation across compiles | same |
| FG11–12 | Budget / unequal-eave / parallel ridges ≠ COMPOSED | same |

## L / T / CROSS voxel evidence (compile output)

Production asserts require `COMPOSED` (or executed topology) plus geometry:

| Topology | Evidence |
|----------|----------|
| **L** | Seam band x∈[7,9], z∈[0,5] retains ≥6 roof columns; audit `Topology.L` |
| **T** | Stem/bar region x∈[4,7], z∈[4,8] retains ≥8 columns; audit `Topology.T` |
| **CROSS** | Four arms (west/east/south/north sample columns) all covered; CROSS_GABLE + ortho may recover from host-bind COINCIDENT |

Example compile logs (focused suite): `COMPOSED group=… topology=L|T|CROSS` with non-empty accepted patch counts.

## Evidence (commands)

| Check | Result |
|-------|--------|
| `RoofCompositionFinalGate02422Test` (FG01–12) | PASS |
| `RoofCompositionCorrectness02422C1Test` (RC + production) | PASS |
| `RoofJunctionExecution02422CTest` (RV) | PASS |
| `ComplexBuildRetest` (99, incl. oct18 family) | PASS (0 failures) |
| Live2221 / Live2252 / Oct20 / MassBooleanSamples (focused) | PASS after scoped mass reseal |
| `scripts/check_architecture.py` | PASS |
| `scripts/check_design_authority_invariants.py` | PASS |
| Full `./gradlew test` | Prior full run: unrelated flakes (`CommunityGameProtocolTest`, `ComponentSourceBindingTest`); roof/ComplexBuild green in focused re-runs |
| Python `tests/test_pr_b_ci_gates.py` | **Not run** — file not present in this tree / pytest path unavailable |

## Design-authority audit

| Finding | File | Classification | Notes |
|---------|------|----------------|-------|
| Per-edge grants + restore | `ComponentEmitPass`, `JunctionGrantIndex` | HARD_CONSTRAINT | No whole-batch grant to every edge |
| Peer `allowsCell` | `PatchOccupancyIndex.isScopedRoofJoin` | HARD_CONSTRAINT | Mutual junction peers only |
| Same-slot foreign MASS under roof footprint (+eave) | `isScopedRoofJoin` | GEOMETRY | Keeps ComplexBuild/pagoda; not aesthetic |
| EdgeBand trim / no winnerMin-2 | `RoofCompositionTrim` | GEOMETRY | |
| Strict COMPOSED + topology triad | `RoofCompositionPlanner`, `RoofCompositionAudit` | GEOMETRY | No fake COMPOSED |
| Keyword / preset / typology routers | — | — | None added |

**Verdict:** PASS (WARN only for host-bind CROSS footprint collapse still requiring intent+ortho recovery — documented, not DESIGN_OVERRIDE).

## Inventory

See `DESIGN_DECISION_INVENTORY.md` entries for Phase 02.4.2.2 Final Gate.

## Next

**Stop here.** Request Phase **02.4.2.3** (high/low abutment / courtyards / traditional roofs) explicitly when ready — do not start it from this gate.
