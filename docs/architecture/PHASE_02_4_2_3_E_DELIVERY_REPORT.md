# Phase 02.4.2.3-E — Delivery Report (in progress)

**Status:** E0 entry gate PASS; E relation analysis started — **slope-join construction NOT claimed**  
**Date:** 2026-12-02  
**Baseline:** `07d758083019512f3a208716fe1c74a15a60cd40`

## Scope (first batch)

| In | Out |
|----|-----|
| Two rectangular orthogonal gables | 3+ roof general composition |
| Different eave / ridge heights (relation) | Arbitrary-angle / curved traditional roofs |
| Clear intersection evidence required | Forced joins from projection alone |
| Reuse D wall-abutment sole path | New parallel roof execution engine |

## E0 — Mandatory entry gate

| Item | Result |
|------|--------|
| No semantic REMOVE on uncommitted invade cells | **Fixed** — only PLACE accepted roof cells |
| Batch simulate before formal commit | **Fixed** — `beginBatch` / `validateInBatch` / `commitBatch` |
| Full BlockState accept filter | **Fixed** — no base-id-only equality |
| Unsafe raw fallback stripped / skipped | **Fixed** — invade/opening never submitted as-is |
| DG08 / DG09 txn + soft-omit | **Added** |
| Accepted sync to RoofSurfaceRegistry | **Fixed** |
| Tower / seal capability claims corrected | **Fixed** in D delivery report |

## E1 — Capability contract

- Supported for **analysis**: orthogonal rectangular gables; different eaves; clear spatial facts.
- Construction of different-eave slope joins: **not open** until ER production geometry evidence exists.
- Wall abutment continues via D sole path (`commitWallAbutmentDeferred`).

## E2 — Actual roof relationship (started)

- `RoofHighLowAudit` evaluates **all spatially relevant** high roofs on a host, not only max `attachmentY`.
- `attachmentY` alone does not prove different-eave slope intersection.
- Distinguishes wall path vs roof–roof facts; ER05 asserts wall abutment does not enter slope-compose kind.

## Construction claim

**None yet.** If slope-join evidence remains insufficient, this phase delivers relation analysis + candidates only.

## Tests

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofLowerToWall02423D1GateTest
                 --tests com.formacraft.server.compiler.RoofDifferentHeight02423ERelationTest
                 --tests com.formacraft.server.compiler.RoofHighLowWallContact02423BCTest
                 --tests com.formacraft.server.compiler.RoofCompositionFinalGate02422Test
```

## Stop

Do not declare E construction PASS without production ER samples. Next: E3 local intersection geometry when E2 facts are green.
