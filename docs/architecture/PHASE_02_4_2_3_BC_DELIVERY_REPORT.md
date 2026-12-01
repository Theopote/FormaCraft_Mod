# Phase 02.4.2.3-B/C — Delivery Report

**Status:** PASS — ready to apply for Phase 02.4.2.3-D (Lower Roof to Wall Execution)  
**Date:** 2026-12-01  
**Baseline:** `1e88e452b8ab0d0dee4ab57a98a012d33b5adf61`

## Scope

Close Task A residuals (A1–A6), then deliver Task B (high/low spatial relation), Task C (actual wall contact), Task D (read-only audit integration), Task E (HB01–HB18), Task F (this report).

**Not in this round:** lower-roof-to-wall construction, Level-3 multi-roof, new roof types, JunctionGrantIndex expansion, 02.4.2.4 courtyard execution.

## Design authority

| Decision | Owner | Classification |
|----------|-------|----------------|
| Retained join evidence source | Java geometry | GEOMETRY |
| Pre-commit topology refuse | Java hard constraint | HARD_CONSTRAINT / GEOMETRY |
| VALID_EMPTY mask vs ABSENT | Java hard constraint | HARD_CONSTRAINT |
| High/low relation labels | Java diagnostics | GEOMETRY (non-binding for construction) |
| Wall contact extraction | Java diagnostics | GEOMETRY (read-only) |

No DESIGN_OVERRIDE. No keyword building/style routers. Relation analysis does **not** authorize trim/cut/COMPOSED grants (`authorizesConstruction() == false`).

## Closures — Task A residuals

| ID | Fix |
|----|-----|
| A1 | TrimResult → retained surfaces; `hasStrongRetainedJoinAcrossBand` (≥2 probes); `relabelAfterRetention` never revives prior labels; empty voxels OK only with retained-band join |
| A2 | `PatchOccupancyIndex.effectivePlaceAt`; topology L/T/CROSS gate **before** `commitBatch`; no UNKNOWN→composed fallback |
| A3 | `roof_region_mask_status` = ABSENT / VALID_NONEMPTY / VALID_EMPTY; VALID_EMPTY skips emit; expected coverage from clipped mask |
| A4 | Outermost `compile()` clears `RoofCompositionAudit` + `RoofSurfaceRegistry.clearPairFacts()` + high/low audit |
| A5 | Shape soft-omit requires ≥50% of failing section on seam (dilate=0) |
| A6 | `recordAcceptedOwnership`; FG09 exact pack3/BlockState match (no material blacklist, no 25% slack) |

## Task B — High/low relation

`RoofHighLowRelation.Kind`:

| Kind | Meaning | Construction? |
|------|---------|---------------|
| LOWER_ROOF_TO_HIGH_WALL | Actual wall contact on high mass | Not authorized |
| ROOF_TO_TOWER_WALL | Actual contact on tower host | Not authorized |
| DIFFERENT_EAVE_INTERSECTION | Roof↔roof surface meet at different eaves | Not authorized |
| VERTICAL_SEPARATION | Stacked / separated surfaces | Not authorized |
| INDEPENDENT | No abutment | — |
| OPENING_CONFLICT | Contact intersects protected opening | Not authorized |
| INVALID_OR_UNKNOWN | Missing domain / budget | — |

EDGE_TOUCH + VERTICAL_SEPARATION alone no longer yields `WALL_ABUTMENT_CANDIDATE` in `RoofJunctionCandidates`.

## Task C — Wall contact

`RoofWallContact.Evidence` includes: roof/host/wall owner ids, outward normal, contact 3D cells, exterior adjacent, interior keep-out, protected openings, vertical interval, completeness.

Distinguishes: ACTUAL_WALL, PROJECTION_ONLY, ROOF_INVADES_*, OPENING_CONFLICT, CANTILEVER_TOUCH, NONE, UNKNOWN. Missing authoritative domain → MISSING_WALL_DATA (not AABB solid wall).

## Task D — Read-only integration

`RoofHighLowAudit.analyzeReadOnly(components)` runs after deferred roof flush in `ComponentEmitPass`. Failures are non-fatal logs. Patches / grants / occupancy unchanged.

## Supported vs not yet open

| Capability | Status |
|------------|--------|
| L/T/CROSS Level-2 pair compose (retained evidence) | Supported |
| High/low relation classification | Supported (analysis) |
| Orthogonal mass/tower exterior wall contact extract | Supported (analysis) |
| Opening / CSG-void exclusion in contact | Supported (analysis) |
| Lower roof → wall trim / reseal execution | **Not open** (02.4.2.3-D) |
| Different-eave slope construction | **Not open** |
| Level-3 multi-roof | Deferred |

## Evidence

### Tests run

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofHighLowWallContact02423BCTest
                 --tests com.formacraft.server.compiler.RoofCompositionFinalGate02422Test
                 --tests com.formacraft.server.compiler.RoofCompositionCorrectness02422C1Test
```

**Result:** PASS (HB01–HB18 + FG + RC).

```
python scripts/check_architecture.py
python scripts/check_design_authority_invariants.py
```

**Result:** PASS / Design authority invariants OK.

### HB matrix (summary)

| ID | Focus | Primary assert |
|----|-------|----------------|
| HB01 | Low gable ↔ high wall | ACTUAL_WALL + LOWER_ROOF_TO_HIGH_WALL |
| HB02 | Low shed ↔ high wall | LOWER_ROOF_TO_HIGH_WALL |
| HB03 | Projection without wall height | not LOWER_ROOF_TO_HIGH_WALL |
| HB04 | Vertical separation | VERTICAL_SEPARATION |
| HB05 | Different eave intersection | DIFFERENT_EAVE_INTERSECTION or surface vertical |
| HB06 | Tower wall | ROOF_TO_TOWER_WALL |
| HB07–08 | Window/door protect | OPENING_CONFLICT |
| HB09 | CSG court void | not ACTUAL_WALL |
| HB10 | Cantilever / invade | invade or cantilever or wall class |
| HB11–13 | Corner / multi-seg / negatives | classifies without crash |
| HB14 | Translation invariance | class + count stable |
| HB15 | Null host | MISSING_WALL_DATA / INVALID_OR_UNKNOWN |
| HB16 | Huge footprint budget | BUDGET_EXCEEDED or capped cells |
| HB17 | Analysis idempotent patches | equal patch counts; no gap |
| HB18 | L compose regression | COMPOSED / executed L |

### Workload notes

- Wall extract probes roof eave footprint × 4-neighbors × height band; budgets `MAX_PROBE_CELLS=200_000`, `MAX_CONTACT_CELLS=50_000`.
- HB16 large 500×500 footprint exercises budget path (sub-second in CI).

## Design-authority audit verdict

**PASS.** Residual A fixes and B/C/D are geometry/diagnostics only. No silent redesign, no preset/typology injection, no construction authorization from relation analysis.

## Stop condition

Stop here. Apply for **Phase 02.4.2.3-D — Lower Roof to Wall Execution** when ready. Do not start 02.4.2.4 from this delivery.
