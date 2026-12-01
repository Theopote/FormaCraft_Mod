# Phase 02.4.2.3-D — Delivery Report

**Status:** PASS (D + D.1 Execution Correctness Gate) — ready for Phase 02.4.2.3-E  
**Date:** 2026-12-02  
**Baseline (B/C):** `99fc013b439665ec04aeacf1ca42004fa4186bd5`  
**D delivery HEAD:** `78e200a88b7fa7b8c2c1e4837c26f157558a6d46`  
**D.1 gate HEAD:** `bd06f8683c04f8a9c6ac87d52e3b943c60454b78` (plus docs/samples follow-ups)

## Scope

Close wall-contact evidence defects from B/C, then deliver first-batch **lower roof → high wall** construction:

| Task | Result |
|------|--------|
| D1 Authoritative roof/wall evidence | Sparse occupied Ys; dual domain + `WallPresenceQuery` (occupancy/semantic); shell alone ≠ ACTUAL |
| D2 Contact geometry / coords | Outward normal wall→roof; fragments; Slot/plan origin; penetrating + openings |
| D3 Independent relationship facts | Roof–roof vs roof–wall independent; no early return on VERTICAL_SEPARATION |
| D4 Freeze first execution scope | Explicit `wall_abutment` / abutment intent only; no high-wall edits |
| D5 Roof-side trim and seal | `LowerRoofToWallExecutor` trims invade / seals exterior adj |
| D6 Atomic execution | Occupancy batch validate→commit / abandon; Kind alone never grants writes |
| D7 Budgets | `MAX_PROBE_3D`, `MAX_CONTACT_CELLS`, `MAX_FRAGMENTS`, `MAX_EXEC_CELLS` |
| D8 HB/DW regression | HB01–HB18 + DW01–DW18 green |
| D9 Building samples | 3 compile samples + exported contact evidence |

**Not in this round:** different-height roof–roof slope construction, Level-3 multi-roof, courtyard execution (02.4.2.4), JunctionGrantIndex expansion for wall abutment.

## Design authority

| Decision | Owner | Classification |
|----------|-------|----------------|
| Sparse roof voxels / no attachY→maxY prism | Java geometry | GEOMETRY |
| ACTUAL_WALL requires authoritative presence | Java hard constraint | HARD_CONSTRAINT / GEOMETRY |
| Opening cells via `ProtectedVoidIndex` | Java hard constraint | HARD_CONSTRAINT |
| Outward normal wall→roof | Java geometry | GEOMETRY |
| Relation Kind construction grant | Denied — intent + evidence gates | HARD_CONSTRAINT |
| Roof-side trim/seal materials | Preserve roof writer BlockState | GEOMETRY (no aesthetic override) |
| Intent gate `wall_abutment` | Explicit plan param only | HARD_CONSTRAINT (opt-in) |
| Intent parse (D.1) | Normalized `RoofJunctionIntent` tokens | HARD_CONSTRAINT (no substring grant) |

No DESIGN_OVERRIDE. No keyword building/style routers. `common` does not depend on `server`; occupancy adapter is `OccupancyWallPresence` implementing `WallPresenceQuery`.

## Closures

### D1 — Evidence
- `RoofWallContact.extract` uses `occupiedYsByXz` (fallback: single surface-height Y), never air prisms.
- Horizontal shell is candidate only; ACTUAL_WALL needs authoritative `SOLID_WALL`.
- Floor/ceiling adjacency excluded via `isHorizontalShell` / `FLOOR_OR_CEILING`.
- Incomplete → `MISSING_WALL_DATA` / `MISSING_ROOF_VOXELS` / `BUDGET_EXCEEDED`.

### D2 — Geometry
- Search dir roof→wall; stored outward normal = opposite (wall→roof).
- Fragments keep local normals; aggregate Evidence dominant normal is diagnostic only.
- Direct invasion of roof voxels into host domain recorded as penetrating.
- `RoofHighLowAudit.analyzeReadOnly(components, slots, wallPresence)` — production passes Slot map + `OccupancyWallPresence.from(patchOccupancy)`.

### D3 — Relations
- `RoofHighLowRelation` keeps roof–roof vertical fact alongside wall contact.
- VERTICAL_SEPARATION does not skip wall analysis.
- Multi-host over capacity → `UNSUPPORTED` (bounded pair analyses).

### D4–D6 — Execution
- `ComponentEmitPass.recordRoofJunctionIntent` + `hasWallAbutmentIntent` gate.
- `LowerRoofToWallExecutor`: EXECUTED / INDEPENDENT / UNSUPPORTED / REJECTED.
- Never PLACE into wall contact cells; openings → UNSUPPORTED.
- Occupancy `beginBatch` → `validateInBatch` → `commitBatch` / `abandonBatch`.

### Opening harden (post-D1 fix)
- Protect Y must match sparse abutment occupied band (tests).
- `finish()` rescans contact/exterior cells against `ProtectedVoidIndex` → `OPENING_CONFLICT`.

## Supported vs not yet open

| Capability | Status |
|------------|--------|
| Low gable / shed → orthogonal high mass wall | **Supported** (intent + ACTUAL_WALL) |
| Low roof → tower exterior wall | **Supported** |
| Opening / protect void blocks execution | **Supported** |
| Roof-side trim + exterior seal | **Supported** |
| Analysis without intent (read-only) | **Supported** (no mutation) |
| Different-eave slope join construction | **Not open** (02.4.2.3-E) |
| Level-3 multi-roof construction | Deferred |
| High-wall edit / opening cut | **Forbidden** (first batch) |

## Evidence

### Tests run

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofHighLowWallContact02423BCTest
                 --tests com.formacraft.server.compiler.RoofLowerToWall02423D1GateTest
                 --tests com.formacraft.server.compiler.RoofLowerToWall02423DSampleTest
                 --tests com.formacraft.server.compiler.RoofCompositionFinalGate02422Test
                 --tests com.formacraft.server.compiler.RoofCompositionCorrectness02422C1Test
```

**Result:** PASS — HB/DW 36, DG 10, Samples 3, FG 18, RC 25; 0 failures.

```
python scripts/check_architecture.py
python scripts/check_design_authority_invariants.py
```

**Result:** Java package boundaries OK / Design authority invariants OK.

### DW matrix (summary)

| ID | Focus |
|----|-------|
| DW01/03 | Independent high roof + wall contact survives |
| DW02 | Low shed → high wall |
| DW04 | Air under roof not contact |
| DW05 | Four outward normals |
| DW06 | Penetrating trim |
| DW07 | Thickness preserved |
| DW08/16 | Openings block execution |
| DW09 | Shell-only / missing presence |
| DW10–13 | Floor, tower, slot, multi-fragment |
| DW14–15 | Order/rename + budget |
| DW17–18 | Wall cells unchanged; compile fingerprint |

### D9 samples

Exported under `docs/architecture/samples/phase_02_4_2_3_d/`:

| Sample | Contact | Relation | Normal | Compile patches | Executor |
|--------|---------|----------|--------|-----------------|----------|
| 1 high main + low gable wing | ACTUAL_WALL (10 cells) | LOWER_ROOF_TO_HIGH_WALL | +X | 2093 | EXECUTED (flush) |
| 2 high main + low shed porch | ACTUAL_WALL (8 cells) | LOWER_ROOF_TO_HIGH_WALL | +X | 1093 | EXECUTED (flush) |
| 3 tower + low connector | ACTUAL_WALL (8 cells) | ROOF_TO_TOWER_WALL | +X | 323 | EXECUTED (flush) |

Contact sample coordinates are plan-space voxels from live extract (not conceptual diagrams). No Minecraft screenshot environment in this CI pass.

### Budgets

| Budget | Cap |
|--------|-----|
| `RoofWallContact.MAX_PROBE_3D` | 200_000 |
| `RoofWallContact.MAX_CONTACT_CELLS` | 50_000 |
| `RoofWallContact.MAX_FRAGMENTS` | 64 |
| `LowerRoofToWallExecutor.MAX_EXEC_CELLS` | 20_000 |

## Design-authority audit verdict

**PASS.**

| Finding | Classification | Notes |
|---------|----------------|-------|
| Dual wall validation + sparse roof | GEOMETRY / HARD_CONSTRAINT | No aesthetic default |
| Intent substring `wall_abutment` | HARD_CONSTRAINT opt-in | Explicit param; not building-class router |
| Executor trim/seal | GEOMETRY | Preserves roof materials; no high-wall rewrite |
| DomainShellWallPresence | Test/analysis helper | Production uses OccupancyWallPresence |

No silent redesign, no HOUSE/TOWER fallback, no preset injection.

## Addendum — Phase 02.4.2.3-D.1 Execution Correctness Gate

Closes P0-01…P0-06 from D acceptance without redesigning relation modules.

| Task | Closure |
|------|---------|
| 1 Contact vs invasion | Confirmed wall → `ACTUAL_WALL`; penetration kept in `penetratingRoofCells`; seal must not re-place trimmed cells |
| 2 Pre-commit | `wall_abutment` / `stepped_attachment` roofs deferred; trim against occupancy then commit |
| 3 Ownership / presence | No surface occupiedYs writer theft; `OccupancyWallPresence` requires PLACE+role/owner; host match on confirm |
| 4 Aggregate gate | By `lowRoofId`; any UNSUPPORTED / opening / multi-host blocks all partial exec |
| 5 Missing seam | Seam = wallContact + outwardNormal absent from kept; local column/neighbor BlockState |
| 6 Accepted output | Occupancy filter + semantic sync; production outcome ThreadLocal |
| 7 Tests | DW06/DW07 tightened; DG01–DG07, DG10–DG12 (DG08/09 deferred — budget/perf soak) |
| 8 Samples | Export helper + **production_outcomes** trim/seal from same compile |

### DG matrix (D.1)

| ID | Focus |
|----|-------|
| DG01 | Penetrating roof trim — helper + production outcome |
| DG02 | Missing-seam seal with local material |
| DG03 | 2–3 block thickness preserved |
| DG04 | Executor never emits wall/opening cells |
| DG05 | Slot offset / negative coords still classify/exec |
| DG06 | Multi-host → overall UNSUPPORTED; no partial trim |
| DG07 | Opening conflict blocks even with other wall contact |
| DG10 | Foreign writer patches not treated as roof-owned |
| DG11 | Component rename/order does not change contact geometry |
| DG12 | No `wall_abutment` intent → no production trim/seal |

### Evidence (D.1)

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofHighLowWallContact02423BCTest
                 --tests com.formacraft.server.compiler.RoofLowerToWall02423D1GateTest
                 --tests com.formacraft.server.compiler.RoofLowerToWall02423DSampleTest
                 --tests com.formacraft.server.compiler.RoofCompositionFinalGate02422Test
```

**Result:** PASS — HB/DW 36, DG 10, Samples 3, FG 18.

```
python scripts/check_dead_code.py
python scripts/check_architecture.py
python scripts/check_design_authority_invariants.py
```

**Result:** OK / 0 new package debt / Design authority invariants OK.

### Known capability boundary

- Flush abutment (already correct) → production `EXECUTED` / `already_flush` (valid no-op).
- Penetration trim proven on helper + DG01; missing-seam seal on DG02.
- Multi-host abutment → aggregate UNSUPPORTED / no partial trim (DG06).
- Opening conflict blocks roof-side exec (DG07); rename/order stable (DG11); intent-off fingerprint safe (DG12).
- Different-height roof–roof slope construction still **not open** (02.4.2.3-E).

## Stop condition

Stop here. Apply for **Phase 02.4.2.3-E — Different-height Roof Junction** when ready. Do not start 02.4.2.4 courtyard execution from this delivery.
