# Phase 02.4.2.3-E — Delivery Report (in progress)

**Status:** E0 entry gate PASS; relation analysis started — **slope-join construction NOT claimed**  
**Date:** 2026-12-02  
**Baseline:** `07d758083019512f3a208716fe1c74a15a60cd40`  
**Design authority:** GEOMETRY / HARD_CONSTRAINT only — no style/building keyword routers.

## Scope

Different-height rectangular gable roof relationship analysis and (later) local intersection construction.
First batch: two orthogonal gables, explicit junction intent/peer, real intersection evidence.

## E0 — Mandatory entry gate (from D.1 Final Closure)

| Fix | Result |
|-----|--------|
| P0-01 No semantic REMOVE on uncommitted candidates | **Done** — only PLACE-commit accepted roof cells |
| P0-02 Batch simulate before formal commit + full BlockState | **Done** — `beginBatch` / `validateInBatch` / `commitBatch`; exact BlockState match |
| P0-03 Unsafe raw fallback blocked | **Done** — invade/opening stripped or skipped; legal independent still commits |
| Peer filter | **Done** — `roof_junction_peer_id` scopes executable hosts |
| DG08 / DG09 | **Done** — txn reject / soft-omit consistency |
| Tower / seal capability claims | **Corrected** in D report — production tower + seam frozen |

### E0 evidence

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofLowerToWall02423D1GateTest
```

**Result:** PASS — DG 14 (incl. DG08/DG09).

## E1 — Capability contract (declared)

**In scope (analysis now; construction later with evidence):**
- Two rectangular gables, orthogonal ridges
- Different eave / ridge heights with real spatial evidence
- Explicit junction intent + optional peer
- Vertical separation must remain independent (no forced join)

**Out of scope:**
- 3+ roof general composition
- Arbitrary angles / traditional curved roofs
- High-wall or opening edits to force a join
- Auto-change of user height / pitch / materials

## E2 — Relationship analysis

- `RoofHighLowAudit` evaluates **all spatially relevant** high roofs on a host (not only max `attachmentY`).
- `attachmentY` alone never proves different-eave slope intersection.
- Wall abutment remains on D sole path (`commitWallAbutmentDeferred`).

### ER tests (analysis)

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofDifferentHeight02423ERelationTest
```

**Result:** PASS — ER01 / ER04 / ER05 / ER06 (4).

| ID | Focus | Status |
|----|-------|--------|
| ER01 | Orthogonal gables, different eave — spatial fact | PASS (analysis) |
| ER04 | Projection overlap + vertical separation — no forced join | PASS |
| ER05 | Low roof → high wall stays on D wall path | PASS |
| ER06 | Eave-adjacent classification | PASS |
| ER02–03, ER07–16 | Local intersection / retained exec / samples | **Not yet** |

## E3–E5 — Construction

**Not delivered.** No production COMPOSED / trim evidence for different-eave slope joins in this pass.
Reuse plan remains: `RoofIntersectionCurves`, `RoofCompositionTrim` / `RoofCompositionVoxels`, shared occupancy batch, 3D `JunctionGrantIndex`.

## Capability statement (honest)

| Capability | Status |
|------------|--------|
| Different-eave / separation relation analysis | **Partial** (ER gates) |
| Multi high-roof host scan (not max-attach only) | **Done** |
| Different-eave slope-join construction | **Not open** |
| Low roof → high wall (D path) | Reused; production flush evidenced |
| Production seam seal | Frozen (D) |
| Tower wall abutment production | Not accepted (D sample3) |

## Stop condition

E0 closed. Relation scaffolding started. **Do not claim E construction PASS.**
Continue E3–E8 only with production ER evidence and samples A/B/C.