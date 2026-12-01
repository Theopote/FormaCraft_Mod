# Phase 02.4.2.3-E / E/F/G — Delivery Report

**Status:** E3–E5 local join + E/F/G production geometry gates — **conditional PASS within declared scope**  
**Date:** 2026-12-02  
**Baseline (E/F/G start):** `81f8c6c1162c417c458a1e3c876764200159a5b8`  
**Design authority:** GEOMETRY / HARD_CONSTRAINT only — Kind alone never grants writes.

## Capability honesty (four layers)

| Layer | Status |
|-------|--------|
| Analysis (spatial facts, kinds, peer/safety split) | **Supported** |
| Candidate geometry (`DifferentEaveLocalJoin` 3D trim/seam) | **Supported** (pair ortho gables) |
| Planner COMPOSED (helper surfaces + verified edge) | **Supported** (Samples A/B) |
| Full production compile COMPOSED | **Supported** for L different-eave positive (`production_differentEaveL_mustCompose`) |

**Frozen / out of scope:** courtyard, Level-3 multi-roof, arbitrary angles, traditional curved intersection, production seam seal, tower wall abutment production claim.

## E/F/G fixes this pass

| Task | Result |
|------|--------|
| 1 Actual eave contract | Planner uses `actualEaveHeight` (exact); `DIFFERENT_EAVE` only when eaveΔ≥1 |
| 2 True 3D retention | Cull only occupied cells whose thickness intervals conflict; vertical gap kept |
| 3 Local seam ownership | Different-eave grants = `grantCells3d()` only; per-cell seam writer |
| 4 Final geometry gate | Composed path: accepted PLACE must match proposed exactly (soft-omit refuses) |
| 5 Analysis residuals | Roof↔roof via `classifyRoofToRoofOnly`; wall host AABB prefilter; peer by_peer intent |
| 6 Production positive | `production_differentEaveL_mustCompose` **requires** COMPOSED + no gap |
| 7 ER regression | ER01–11 tightened; no silent `return` on positive cases |
| 8 Samples | A/B planner COMPOSED; C refuse; A production compile forced |

## Verification

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofDifferentHeight02423ERelationTest
./gradlew.bat test --tests com.formacraft.server.compiler.RoofDifferentHeight02423EExecTest
./gradlew.bat test --tests com.formacraft.server.compiler.RoofCompositionFinalGate02422Test
./gradlew.bat test --tests com.formacraft.server.compiler.RoofLowerToWall02423D1GateTest
```

**Result:** PASS (focused suites).

| ID | Focus | Status |
|----|-------|--------|
| ER01 | Orthogonal SURFACE_INTERSECTION + local plan | PASS |
| ER02 | Same pitch / different ridge → intersection | PASS |
| ER03 | Different pitch executable curve | PASS |
| ER04 | Vertical separation refuse | PASS |
| ER05 | Wall path | PASS |
| ER06 | Eave touch ≠ slope trim | PASS |
| ER07 | Outside-band BlockState exact | PASS |
| ER08 | 3D authorized trim only (per writer) | PASS |
| ER08b | Vertical gap in band not trimmed | PASS |
| ER09/09b | Kind not lumped / same eave ≠ DIFFERENT_EAVE | PASS |
| ER10 | actual eave ≠ attachmentY | PASS |
| ER11 | Audit same-host roof↔roof | PASS |
| Sample A | Planner COMPOSED + retain outside band | PASS |
| Sample B | Different pitch planner COMPOSED | PASS |
| Sample C | Vertical separation not COMPOSED | PASS |
| Production | Full compile **must COMPOSE** | PASS |

## Design authority audit (delta)

| Finding | Classification | Notes |
|---------|----------------|-------|
| Exact accept / compose geometry gate | HARD_CONSTRAINT | No 50% / topology-only success |
| Safety ≠ peer | HARD_CONSTRAINT | Foreign invade blocks success when peer scoped |
| Actual eave algorithm choice | GEOMETRY | Not attachmentY alone |
| 3D thickness-interval trim | GEOMETRY | Not XZ upper-envelope |
| Peer by_peer intent filter | FORMAT / intent scope | Explicit user/AI literals |

**Verdict: PASS** — no DESIGN_OVERRIDE; unsupported stays UNSUPPORTED.

## Stop condition / next

Within declared first-batch scope (2 ortho rectangular gables, explicit junction, real intersection), Phase 02.4.2.3 can close after documenting production sample export artifacts.

**Next phase:** `02.4.2.4` Courtyard & Inner/Outer Roof Edges — do not start Level-3 / curved / complex seal here.
