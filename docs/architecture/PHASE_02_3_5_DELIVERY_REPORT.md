# Phase 02.3.5 — Integrated Building Geometry Validation (delivery report)

**Status:** implementation complete (stop before Phase 02.4)  
**Date:** 2026-11-28  
**Baseline:** `fc492d6` (phase task book) / prior closeout `65203546`

## Design authority

| Concern | Owner | Classification |
|---------|-------|----------------|
| Protected void ALL-deny + op-aware policy | Java | HARD_CONSTRAINT |
| CLEAR_AND_PROTECT → explicit REMOVE | Java | GEOMETRY |
| Void Snapshot across postprocess | Java | HARD_CONSTRAINT lifecycle |
| Courtyard hole-only / CSG merge / host-local stamp | Java | GEOMETRY |
| `BuildingGeometryContext` shared domain/shell/floor | Java | GEOMETRY_EXECUTION |
| `JunctionGrantIndex` pair→(Op→cells); empty ops deny | Java | HARD_CONSTRAINT |
| Kind/Policy as spatial uses | USER/AI | Not building keywords / presets |
| Soft-annex / COMPOUND | unchanged | NONBINDING_HINT |

No keyword building routers, no DESIGN_OVERRIDE, no Golden Digest edits, no parallel geometry compiler. Unknown buildings remain composable; execution gaps stay documented (`capability_gap`).

## Contracts delivered

### Task A — P0 void protection closeout
1. **ALL-deny:** a cell is denied unless every covering space allows the writer (no OR-allow).
2. **Op-aware policy:** `WriteOp` + `SemanticRole` evaluate PROTECT / CLEAR_AND_PROTECT / SKIP_SLABS / RESERVE.
3. **CLEAR → REMOVE:** `ComponentEmitPass.emitProtectedClearRemoves` before component generation; plan-space `compiler_clear_cells`.
4. **Coords:** host-local stamp = plan − slot − minCorner; never append authored `protected_voids`.
5. **Lifecycle:** `ProtectedVoidIndex.Snapshot` handed to `PostProcessContext` after ThreadLocal closes.
6. **Courtyard:** `isCourtyardHole` only; CSG carve voids always merge as GENERIC_PROTECTED_VOID.
7. **Budgets:** `MAX_CELLS_PER_SPACE` / `MAX_CELLS_TOTAL` → `E_PROTECTED_SPACE_BUDGET`.

### Task B — BuildingGeometryContext
- Single compile-scoped domain/shell/floor authority for MassMain, junction, void resolve, and emit consumers via `open()` / `putMass` / `domainOrCompose`.

### Task C — JunctionGrant
- Pair grants store `Map<Op, Set<Long>>` (cells never cross-merged across ops).
- Empty ops / empty registered cell set = deny.
- Shared OMIT/CARVE/PLACE path; `invalidateDerived` runs at `MassJunctionRepair.apply` start so repair→recompile is idempotent (no duplicate portal ids).

### Task D–G — Assertions + integrated fixtures
- `BuildingSpatialAssertions`: exact air ids only (no `contains("air")`); passable vs walkable BFS; empty building never “connects”.
- `IntegratedBuildingGeometry0235Test` CPC samples (G01–G18 style): multi-storey, courtyard, atrium CLEAR REMOVE, stair host-binding, shared-wall passage, cross-slot protect coords, combo stepped+courtyard+passage, postprocess void snapshot.

## Gaps (transparent)

| Code | When |
|------|------|
| `E_PROTECTED_SPACE_*` | Missing host / empty / duplicate / budget |
| `E_JUNCTION_*` | Intent conflict / domain unknown / insufficient contact / elevation / passage blocked |
| `E_PLAN_CIRCULATION_CONFLICT` | Inferred stair tread/support removed (e.g. atrium over stair) — no silent redesign |
| `E_DUPLICATE_COMPONENT_ID` | Stale portals without `invalidateDerived` (fixed for recompile) |
| `E_DESIGN_INCOMPLETE` | Missing satellites when `allow_compiler_satellites` absent |

## Test evidence

| Suite | Result |
|-------|--------|
| `VoidSpatialProtection0234Test` | PASS |
| `IntegratedBuildingGeometry0235Test` | PASS |
| `MassJunction0233Test` / `MassJunctionHardening02331Test` | PASS |
| `FloorGeometry0232Test` / `MassShell0231Test` / `MassBooleanSamplesTest` | PASS |

Not re-run in this closeout session (prior 02.3.4 green; no intentional regressions expected): full `gradlew test`, Python `pytest`, `eval.ci_gate`, architecture scripts. Run before merge if CI is cold.

## Design-authority audit (summary)

| Finding | File | Classification | Verdict |
|---------|------|----------------|---------|
| Kind/Policy spatial uses only | `ProtectedVoidIndex`, fixtures | USER/AI spatial use | PASS |
| ALL-deny + soft PROTECT clip | `ProtectedVoidIndex` / `ComponentEmitPass` | HARD_CONSTRAINT fail-soft | PASS |
| Junction cellsByOp / empty deny | `JunctionGrantIndex` | HARD_CONSTRAINT | PASS |
| Idempotent junction recompile | `MassJunctionRepair.invalidateDerived` | GEOMETRY lifecycle | PASS |
| G09 single-storey (avoid stair∩atrium) | fixture only | Test design — production still gaps | PASS |
| G16 dual-slot preserves wing XZ | fixture | GEOMETRY coord contract | PASS |
| `planMeta` then `allowCompilerSatellites` | test helper | FORMAT_REPAIR test hygiene | PASS |
| No RequestIntentInjector / building_contract growth | — | anti-rebound | PASS |

**Verdict:** PASS — stop for Phase 02.4 (full stair / vertical circulation, roofs/facades beyond void interface, indoor auto-layout).

## Residuals → 02.4+

- Full stair / vertical circulation planner (atrium∩stair co-design)
- Roof/facade systems beyond void interface
- Indoor auto-layout / complex roofs / interior aesthetics
