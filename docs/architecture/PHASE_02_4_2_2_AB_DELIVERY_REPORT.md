# Phase 02.4.2.2-A/B — Authoritative Roof Surfaces & Intersection

**Status:** A/B implemented — stop before 02.4.2.2-C valley/ridge voxel carving.  
**Date:** 2026-11-30  
**Baseline:** `2ccbfd2` + this working tree

## Design authority

| Concern | Owner | Classification |
|---------|-------|----------------|
| `roof_junction_intent` / peer maps | USER/AI | Design authority — Java validates only |
| Plan-space surface heights / overlap / intersection | Java from real emit | GEOMETRY |
| Roof type / pitch / composition | USER/AI | unchanged |
| Valley / ridge voxel carve | deferred 02.4.2.2-C | out of scope |

No parallel `RoofGenerator`, no keyword typology router, no silent style substitution.

## 1. Authoritative capture chain

```
RoofGenerator patches → slot shift → trimCollidingRoofOverhang
  → RoofSurfaceQuery.fromEmittedPatches (Plan-space)
  → RoofSurfaceRegistry.put
  → RoofRelationAudit.inspect (while registry scope open)
```

- Registry opened in `ComponentPlanCompiler` with grants/voids/semantics (spans emit + audit).
- Capture after trim + provenance stamp, before occupancy commit boundary completes.
- Heights = max PLACE Y per XZ from real patches (not a second slope algorithm).

## 2. Plan-space contract

- Surfaces stored after slot translation.
- Cross-slot host bind emits soft `E_ROOF_CROSS_SLOT_UNSUPPORTED` (no silent wrong transform).
- Openings captured post `clipOpenSky` via omit mask translated to Plan.

## 3. Spatial relation fixes

- Core vs eave horizontal facts recorded separately.
- Vertical: `UNKNOWN | VERTICAL_SEPARATION | SURFACE_TOUCH | SURFACE_INTERSECTION | COINCIDENT_SURFACE`.
- Missing heights → `UNKNOWN` + `MISSING_HEIGHTS` (never attach-Δ as separation).
- Bilateral contacts; `swapped()` exchanges A/B boundaries and containment direction.
- Budget trip → `Horizontal.UNKNOWN` / `BUDGET_EXCEEDED` (not fake `DISJOINT`).

## 4. Intent + peer scope

- `diagnoseMismatch` checks `conflict` before inactivity (P0-05).
- `roof_junction_by_peer` → `roof_junction_peer_id` scopes top intent → unscoped top → UNSPECIFIED.
- Invalid tokens / self-peer → conflict diagnostics.
- `INDEPENDENT` + confirmed `VERTICAL_SEPARATION` allows projected overlap.

## 5. Continuous + discrete intersection

- `RoofSurfaceIntersection`: interval touch/intersect, coplanar columns, adjacent sign-change crossings, connected segments.
- Opposite-sign Δh on overlap ⇒ `SURFACE_INTERSECTION` even when zero lands on a sample.
- No max/min merge valley; no carve.

## 6. Candidates

- Bilateral boundaries, segments, coplanar, possible join **labels only**.
- Host keep-out prefers `BuildingGeometryContext` domain XZ projection.

## 7. Quality / budget

- Support seeds require plane-band ∩ (support XZ or face-adjacent).
- Post-trim `validateQuality` re-check in EmitPass.
- Pair budget enforced in `RoofRelationAudit`.

## 8. RS01–RS18 evidence

| Suite | Result |
|-------|--------|
| `RoofSpatialRelation02421Test` (updated RJ08/09/12 + intent/peer/swap) | PASS |
| `RoofSurfaceIntersection02422Test` (RS01–RS18) | PASS |

## 9. CI

Focused Java roof suites green (2026-11-30). Broader `./gradlew test` / Python / quality / architecture to be re-confirmed on PR closeout.

## 10. Known capability bounds

- No valley/ridge voxel execution (02.4.2.2-C).
- Continuous profile hints still secondary to discrete emit heights.
- Full multi-eave traditional systems and high/low roof construction deferred.
- Cross-slot host bind remains diagnostic, not a general transform.

## Requested next phase

Phase 02.4.2.2-C — Ridge & Valley Voxel Execution.
