# Phase 02.4.2.3-D — Delivery Report

**Status:** PASS (D + D.1 Final Closure) — ready for Phase 02.4.2.3-E  
**Date:** 2026-12-02  
**Baseline (B/C):** `99fc013b439665ec04aeacf1ca42004fa4186bd5`  
**D delivery HEAD:** `78e200a88b7fa7b8c2c1e4837c26f157558a6d46`  
**D.1 gate HEAD:** `bd06f8683c04f8a9c6ac87d52e3b943c60454b78`  
**D.1 Final Closure:** uncommitted on master (sole-path + accepted txn + strict presence)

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
| Low gable / shed → orthogonal high mass wall | **Supported** (production flush / already_flush) |
| Low roof → tower exterior wall | **Helper analysis only** — production evidence insufficient |
| Opening / protect void blocks execution | **Supported** |
| Roof-side penetrating trim | **Helper supported**; production trim when candidate invades |
| Production missing-seam seal | **Frozen** — insufficient production evidence |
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
| 3 tower + low connector | helper ACTUAL_WALL (8) | helper ROOF_TO_TOWER_WALL | +X | 323 | production INDEPENDENT (no_executable_wall_host) — **not production-supported** |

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
| 7 Tests | DW06/DW07 tightened; DG01–DG07, DG10–DG14 (DG08/09 deferred — budget/perf soak) |
| 8 Samples | Export helper + **production_outcomes** trim/seal from same compile |

## Addendum — Phase 02.4.2.3-D.1 Final Closure

Closes dual-path / premature EXECUTED / accepted-output / wall-presence / conservative seam P0s.

| Task | Closure | Classification |
|------|---------|----------------|
| 1 Single execution authority | Deleted `applyLowerRoofToWallExecutions`; sole entry `commitWallAbutmentDeferred`; audit read-only | HARD_CONSTRAINT |
| 2 Unified evidence gate | Reuses `RoofHighLowAudit.analyzeRoofAgainstMasses` + `MAX_PAIR_ANALYSES`; multi-host / opening / budget block | HARD_CONSTRAINT |
| 3 Accepted txn closure | Propose → validate → commit → `filterAcceptedPatches` → registry/semantics/result; then `EXECUTED` | HARD_CONSTRAINT |
| 4 Strict wall presence | PLACE-first; stale semantic WALL → ABSENT; outward-normal shell check | HARD_CONSTRAINT / GEOMETRY |
| 5 Conservative seam | Seal only design `exteriorAdjacent` / fragment roofAdj; 3D material; no global fallback | GEOMETRY |
| 6 Production regression | DG01/05/06 tightened; DG13 sole flush; DG14 stale semantic | — |
| 7 Samples + close | Samples export sole path; helper trim + production flush/no-op evidenced | — |

### DG matrix (D.1 Final)

| ID | Focus |
|----|-------|
| DG01 | Helper penetrating trim; production sole EXECUTED (flush or trim) |
| DG02 | Design-abutment missing seam seal + local 3D material |
| DG03 | 2–3 block thickness preserved |
| DG04 | Executor never emits wall/opening cells |
| DG05 | Slot offset / negative coords must authorize exec |
| DG06 | Two executable hosts → production UNSUPPORTED; zero trim/seal |
| DG07 | Opening conflict blocks roof-side exec |
| DG10 | Foreign writer patches not treated as roof-owned |
| DG11 | Rename/order does not change contact geometry |
| DG12 | No `wall_abutment` → no production trim/seal |
| DG08 | Txn reject must not EXECUTED; foreign wall semantic survives |
| DG09 | Soft-omitted protected cells absent from final PLACE |
| DG13 | Flush abutment → sole EXECUTED already_flush |
| DG14 | Stale semantic WALL without PLACE → ABSENT |

### Evidence (D.1 Final + E0)

```
./gradlew.bat test --tests com.formacraft.server.compiler.RoofHighLowWallContact02423BCTest
                 --tests com.formacraft.server.compiler.RoofLowerToWall02423D1GateTest
                 --tests com.formacraft.server.compiler.RoofLowerToWall02423DSampleTest
                 --tests com.formacraft.server.compiler.RoofCompositionFinalGate02422Test
```

**Result:** PASS — HB/DW 36, DG 14, Samples 3, FG 18.

```
python scripts/check_dead_code.py
python scripts/check_architecture.py
python scripts/check_design_authority_invariants.py
```

**Result:** OK / 0 new package debt / Design authority invariants OK.

### Known capability boundary

- Flush abutment → production `EXECUTED` / `already_flush` (valid no-op; sample1).
- Helper invading voxels → non-zero trim (DG01 helper, DW06, sample1 helper).
- Production gable emit often has `pen=0` vs hollow shell → already_flush; trim runs when candidate voxels invade.
- Production seam fill: helper DG02 supported; production seal not claimed unless `sealed>0` (currently frozen / rare).
- Multi-host abutment → aggregate UNSUPPORTED / no partial trim (DG06).
- Different-height roof–roof slope construction still **not open** (02.4.2.3-E).

## Addendum — E0 entry gate (consumed by Phase E)

D.1 conditional PASS leftovers closed without a D.2 phase:

1. Removed uncommitted-candidate semantic `REMOVE` (no foreign wall ownership wipe).
2. Wall abutment uses occupancy batch simulate → accept → commit; full BlockState equality.
3. Unsafe raw fallback (invade / opening) strips or skips — never submits known-bad raw roof.
4. DG08 / DG09 added as transaction correctness (not perf soak).

See `docs/architecture/PHASE_02_4_2_3_E_DELIVERY_REPORT.md`.

## Stop condition

D closed under declared capabilities. Phase E continues for different-eave **relation** first; do not start 02.4.2.4 courtyard execution from this delivery.
