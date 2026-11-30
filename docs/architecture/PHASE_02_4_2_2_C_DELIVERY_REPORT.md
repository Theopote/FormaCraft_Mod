# Phase 02.4.2.2-C — Ridge & Valley Voxel Execution

**Status:** C implemented — stop before 02.4.2.3 high/low abutment.  
**Date:** 2026-11-30

## Design authority

| Decision | Owner | Classification |
|----------|-------|----------------|
| `roof_junction_intent` / peer | USER/AI | Design authority — Java validates + executes when intent allows |
| Intersection curves, trim, valley/ridge voxels | Java | GEOMETRY |
| Roof type / pitch / composition topology | USER/AI | Unchanged; unsupported → diagnose / safe skip |

No parallel `RoofGenerator`. No keyword building routers. Native L-hip / L-mansard / CrossGable paths retained.

## Pipeline

```
USER/AI junction intent
  → existing RoofGenerator candidates (deferred commit for junction groups)
  → folded surface roles + accepted footprints
  → connected intersection curves + slope JoinClass
  → trim (overlap-band upper envelope when equal-eave ortho gable×gable)
  → valley/ridge voxelization
  → multi-writer occupancy validate → atomic commit (or raw fallback)
```

## Task A — Evidence gate

- PLACE/REMOVE last-write-wins fold before height capture.
- Prefer `Role.ROOF` cells; sparse `occupiedYsByXz` (no solid minY..maxY thickness).
- Accepted eave = post-trim occupied XZ only (no theoretical `expandOverhang` merge).
- Same-Y shared voxels = INTERSECT.
- Removed global `hMin<0 && hMax>0` ⇒ intersection; use per-component sign straddle + adjacent crossings inside 4-connected domains.
- Slope-based `JoinClass` (VALLEY/RIDGE/HIP/COPLANAR_SEAM) — not intersect⇒valley.
- `Evidence.swapped()` / `Query.swapped()` negate deltas and reverse crossings.
- Cross-slot host bind: hard skip (no shared-slot transform); `E_ROOF_CROSS_SLOT_UNSUPPORTED` warning.
- Pair facts published with registry scope; immutable snapshot survives scope close for post-compile audit.

## Tasks B–G — Composition

- `RoofCompositionPlanner` detects L/T/CROSS groups from VALLEY_JOIN / CROSS_GABLE / peer maps for rectangular gables.
- `ComponentEmitPass` defers occupancy/`result` commit for group members; flushes after emit loop.
- `RoofIntersectionCurves`, `RoofCompositionTrim`, `RoofCompositionVoxels` execute geometry.
- Order-independent group flush; occupancy failure → soft skip of destructive trim, raw per-roof commit with junction overwrite grant (no half-trimmed roofs left in occupancy without result).

## Evidence

| Suite | Result |
|-------|--------|
| `RoofJunctionExecution02422CTest` (RV01–RV22) | PASS |
| `RoofSurfaceIntersection02422Test` (RS01–RS18, tightened RS14/15/17) | PASS |
| `RoofSpatialRelation02421Test` | PASS (prior run in session) |

### L/T/CROSS structure

- **L:** edge-touching orthogonal gables + `valley_join` peer map; seam band retains roof cells (RV16–17).
- **T:** main + wing valley peers compile (RV18).
- **CROSS:** `cross_gable` intent; order-independent column footprint size (RV19–20).

## Known bounds (carry to 02.4.2.3)

- Multi-eave traditional, non-ortho angles, high/low abutment: out of scope.
- Cone/dome joins: out of scope.
- Composition occupancy may soft-fallback to raw emit when host overwrite policy rejects trimmed batches; valley voxels still produced when occupancy accepts composed batch.
- Cross-slot composition groups are non-executable (hard refuse bind + non-executable group).

## Next

Request Phase **02.4.2.3** high/low abutment when ready.
