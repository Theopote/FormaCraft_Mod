# Phase 02.4.2.3-E — Delivery Report

**Status:** E0 closed · E2 analysis strengthened · **E3–E5 local intersection path opened (gated)**  
**Date:** 2026-12-02  
**Baseline (start):** `40e1ff96ae02235b804ba467b58007d630fb2ec9`  
**Design authority:** GEOMETRY / HARD_CONSTRAINT only — Kind alone never grants writes.

## Capability honesty (three layers)

| Layer | Status |
|-------|--------|
| Analysis (spatial facts, kinds, peer/safety split) | **Open** |
| Candidate geometry (`DifferentEaveLocalJoin` plan / curves / local band) | **Open** (pair ortho gables) |
| Formal production COMPOSED from full compile | **Conditional** — planner path evidenced; production compile asserted honestly (composed **or** no fake success) |

**Still frozen:** courtyard roofs, Level-3 multi-roof, traditional curved intersection, production seam seal, tower wall abutment production claim.

## Task 1 — Entry defects

| Fix | Result |
|-----|--------|
| Delete 50% `acceptedGeometryOk` | **Done** — `acceptedGeometryExact` (PLACE key + full BlockState) |
| Soft-omit incomplete roof | Rejected (`accepted_geometry_mismatch`); no EXECUTED |
| Split `allSafetyHits` / `authorizedPeerHits` | **Done** — safety uses all hosts; peer scopes construction only |
| Peer matches host + roof id + `roof_junction_by_peer` | **Done** |
| Unsafe fallback | Still strips invade/opening; never marks EXECUTED |

## Task 2 — Separate roof / wall queries

`RoofHighLowAudit`:
- `analyzeRoofToRoof` — same-host / multi high-roof / high-ridge; **no** mass `topY ≤ attachmentY` filter
- `analyzeRoofToWall` — mass height filter; **one wall evidence per host**
- Cheap AABB prefilter → budget → classify

## Task 3 — Strict intersection facts

`RoofHighLowRelation.Kind` now distinguishes:
`DIFFERENT_EAVE_INTERSECTION` (SURFACE_INTERSECTION only), `SURFACE_TOUCH`, `COINCIDENT_SURFACE`, `EAVE_CONTACT`, `VERTICAL_SEPARATION`.

- `suggestsDifferentEaveSlopeTrim()` requires SURFACE_INTERSECTION
- `actualEaveHeight` / `actualRidgeHeight` ≠ attachmentY alone

## Task 4–5 — Local curves + retained exec

New `DifferentEaveLocalJoin`:
- Requires true SURFACE_INTERSECTION + ≥2 samples (crossings / discrete / segments)
- Local band = seam dilation ∩ overlap (not full AABB envelope)
- Retained trim only inside local band; outside unchanged
- Wired into `RoofCompositionPlanner` as **independent** path when `!equalEave` (equal-eave gate kept for old envelope)

## Task 6 — Transaction

Wall abutment path unchanged: propose → batch simulate → exact accept → commit → EXECUTED.  
Composition path reuses existing grant / occupancy contracts; `sameSlotRoofJoin` not widened.

## Task 7 — Regression

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofDifferentHeight02423ERelationTest
./gradlew.bat test --tests com.formacraft.server.compiler.RoofDifferentHeight02423EExecTest
./gradlew.bat test --tests com.formacraft.server.compiler.RoofCompositionFinalGate02422Test
./gradlew.bat test --tests com.formacraft.server.compiler.RoofLowerToWall02423D1GateTest
./gradlew.bat test --tests com.formacraft.server.compiler.RoofHighLowWallContact02423BCTest
```

| ID | Focus | Status |
|----|-------|--------|
| ER01 | Orthogonal ridges → SURFACE_INTERSECTION + local plan | **PASS** |
| ER02 | Same pitch / different ridge band | **PASS** |
| ER03 | Different pitch curve / honest refuse | **PASS** |
| ER04 | Vertical separation | **PASS** |
| ER05 | Wall path not slope-compose | **PASS** |
| ER06 | Eave touch ≠ slope trim | **PASS** |
| ER07 | Thickness / outside band retained | **PASS** |
| ER08 | Cull only inside local band | **PASS** |
| ER09 | Kind not lumped | **PASS** |
| ER10 | attachmentY ≠ eave/ridge | **PASS** |
| Sample A | Different-eave local COMPOSE | **PASS** (planner) |
| Sample B | Different pitch | **PASS** (honest) |
| Sample C | Vertical separation not COMPOSE | **PASS** |
| ER11–16 / full Golden | Partial / follow-up | Not all claimed |

## Task 8 — Samples

- `docs/architecture/samples/phase_02_4_2_3_e/sampleA_different_eave_ortho_gables.md`
- `docs/architecture/samples/phase_02_4_2_3_e/sampleB_different_pitch.md`
- `docs/architecture/samples/phase_02_4_2_3_e/sampleC_vertical_separation.md`

## Stop condition

Do **not** claim full E/F/G joint acceptance until production compile sample exports final coords/BlockState/writer/seam diffs for a positive COMPOSED case without helper-only surfaces.

## Design authority notes

- No new style/building keyword routers
- Keyword peer params are explicit user/AI literals (FORMAT / intent scope)
- Defaults none for architectural form; geometry gates only
