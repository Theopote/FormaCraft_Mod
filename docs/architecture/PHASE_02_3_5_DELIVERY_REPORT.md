# Phase 02.3.5 — Final Closeout Gate (delivery report)

**Status:** Final Closeout complete — **stop before Phase 02.4 roofs**  
**Date:** 2026-11-29  
**Baseline:** `24a92260`

## Design authority

| Concern | Owner | Classification |
|---------|-------|----------------|
| Fail-closed CSG `DomainStatus` (no footprint fallback) | Java | HARD_CONSTRAINT / anti-DESIGN_OVERRIDE |
| `BuildingGeometryContext` after freeze → junction → void → emit | Java | GEOMETRY_EXECUTION lifecycle |
| Live `deniesWriter` + cell→spaces reverse index (no per-query Snapshot) | Java | HARD_CONSTRAINT + perf |
| `PatchSemanticIndex` per-cell role sidecar | Java | GEOMETRY (wire format unchanged) |
| CLEAR ALL-deny writer + pre-loop volume budget | Java | HARD_CONSTRAINT |
| `JunctionGrantIndex.putOp` / merge carve∪floor / reentry clear | Java | HARD_CONSTRAINT |
| `FinalSpatialValidator` role-aware occupancy + CLEAR empty | Java | HARD_CONSTRAINT fail-closed |
| Kind/Policy as spatial uses | USER/AI | Not building keywords / presets |
| Roof readiness = existing APIs only | Java contract | No roof algorithms in 02.3.5 |

No keyword building routers, no DESIGN_OVERRIDE, no Golden Digest edits, no parallel geometry compiler, no `RequestIntentInjector` / `building_contract.py` growth. Unknown buildings remain composable; execution gaps stay documented (`capability_gap`).

## P0 contracts (Tasks A–E)

### A — Fail-closed domains
- `DomainStatus`: `VALID_DOMAIN` / `VALID_EMPTY` / `UNSUPPORTED` / `INVALID` / `NONE`.
- CSG failure **never** falls back to footprint extrusion.
- Geometry context opened after freeze and spans junction → void → emit.

### B — Zero-copy void queries
- Live `ProtectedVoidIndex.deniesWriter` uses reverse `cell→spaces` index.
- Snapshot created once for postprocess / final validation (counters + test).

### C — Per-patch semantics
- `PatchSemanticIndex` sidecar; MassMain stamps WALL/FLOOR; EmitPass stamps surviving PLACE roles.
- Policy-aware clip — not policy-blind `protectedVoidKeys` for emit gate.

### D — CLEAR + budget
- CLEAR writer is ALL-deny across covering spaces; occupancy commit after clear.
- Pre-loop volume budget; CSG protect gaps are explicit, not silent.

### E — Junction putOp
- `putOp` per op; multi-junction merge; CARVE on REMOVE; missing grants deny.
- `plan_meta` grants cleared on reentry / `invalidateDerived`.

## Validation + fixtures (Tasks F–G)

### G — Final spatial validator
- Wired at end of CPC postprocess occupancy.
- Role-aware: PROTECT/CLEAR forbid solids; SKIP_SLABS forbids floors; RESERVE honors `allow_roles` via semantic snapshot (not fake GENERIC writer host checks).
- CLEAR cells must be empty → `E_PROTECTED_CLEAR_NOT_EMPTY`.

### F — G01–G18 + negatives
- `IntegratedBuildingGeometry0235Test` — positive G01–G18 hard spatial acceptance.
- `IntegratedBuildingGeometryNegatives0235Test` — fail-closed negatives.
- Metamorphic translate/reorder covered in integrated suite.
- Fixture notes: G09/G11 explicit stairs with run≥rise; G12 single elevated plate (avoids stair∩pilotis CLEAR); G18 shared-wall seam (not AABB-edge open_connection PLACE conflict).

## Task H — Roof readiness (APIs only)

| API | Roof consumer use |
|-----|-------------------|
| `BuildingGeometryContext.get(hostId)` | Per-mass host entry |
| `Entry.domain()` / `DomainStatus` | Usable vs fail-closed CSG |
| `CsgResult.footprintAt(y)` | Per-Y roof plate (not global AABB) |
| `ProtectedVoidIndex.Snapshot` + reverse index | Top openings / atrium skylights |

Tests: `RoofReadiness0235Test` — stepped top≠base, protect snapshot, fail-closed non-box CSG. **No roof pitch/shape algorithms.**

## Gaps (transparent)

| Code | When |
|------|------|
| `E_PROTECTED_SPACE_*` / `E_PROTECTED_VOID_FILLED` / `E_PROTECTED_CLEAR_NOT_EMPTY` | Host/empty/duplicate/budget; unauthorized fill; CLEAR residual |
| `E_JUNCTION_*` | Intent conflict / domain unknown / contact / elevation / passage |
| `E_PLAN_CIRCULATION_CONFLICT` | Stair tread/support removed after emit (e.g. clear over flight) |
| `E_MASS_CSG_*` / DomainStatus UNSUPPORTED\|INVALID | Non-box / invalid CSG — no footprint disguise |
| `E_PATCH_CONFLICT` | Unauthorized PLACE overwrite |
| `E_DUPLICATE_COMPONENT_ID` | Stale portals without invalidateDerived |

## Test evidence

| Suite | Result |
|-------|--------|
| `IntegratedBuildingGeometry0235Test` | PASS |
| `IntegratedBuildingGeometryNegatives0235Test` | PASS |
| `RoofReadiness0235Test` | PASS |
| `com.formacraft.server.compiler.*023*` / Void / Junction filters | PASS |
| `com.formacraft.server.compiler.*` (full package) | PASS (2026-11-29) |
| `python -m eval.ci_gate --quick` | NOT RUN to green — host Python missing `pydantic` (`ModuleNotFoundError`); diversity steps OK before assembly_repair import |

## Design-authority audit (summary)

| Finding | File | Classification | Verdict |
|---------|------|----------------|---------|
| CSG→footprint ban + DomainStatus | `BuildingGeometryContext` | HARD_CONSTRAINT anti-override | PASS |
| Live deniesWriter + reverse index | `ProtectedVoidIndex` | HARD_CONSTRAINT | PASS |
| PatchSemanticIndex + EmitPass stamp | sidecar / EmitPass | GEOMETRY | PASS |
| FinalSpatialValidator role-aware RESERVE | `FinalSpatialValidator` | HARD_CONSTRAINT | PASS |
| Kind/Policy spatial uses only | voids / fixtures | USER/AI spatial use | PASS |
| G fixtures spatial only (no typology presets) | `IntegratedBuildingGeometry0235Test` | Test GEOMETRY | PASS |
| Roof readiness APIs only | `RoofReadiness0235Test` | Contract — no 02.4 roofs | PASS |
| No RequestIntentInjector / building_contract growth | — | anti-rebound | PASS |

**Verdict:** PASS — **stop for Phase 02.4** (roofs/facades, full vertical circulation planner, indoor auto-layout).

## Residuals → 02.4+

- Roof / facade systems consuming `footprintAt` + void openings (algorithms start here)
- Full stair / vertical circulation co-design with atrium/pilotis clears
- Indoor auto-layout / complex roofs / interior aesthetics
- Optional: EmitPass box-path MassMain should stamp WALL/FLOOR like CSG path (clip already fail-soft)
