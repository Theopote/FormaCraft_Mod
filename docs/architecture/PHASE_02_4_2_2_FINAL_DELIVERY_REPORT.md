# Phase 02.4.2.2 — Final Delivery (Capability Freeze)

**Status:** Closed — Level-2 pair composition frozen. **Stop before 02.4.2.3.**  
**Date:** 2026-12-01  
**Baseline (freeze plan):** `fbe0b05` / prior Final Gate worktree.

## Capability freeze statement

| Level | Scope | Status |
|-------|--------|--------|
| **Level-1** | Native single-roof generators (hip / shed / xieshan / wudian / L-hip / CrossGable module, etc.) | **Retained** — untouched by composition path |
| **Level-2** | Exactly **two** rectangular equal-eave ortho gables with verified `VALLEY_JOIN` / `CROSS_GABLE` → executable **L / T / CROSS** | **Frozen** — only supported multi-roof `COMPOSED` path |
| **Level-3** | 3+ roofs, shared A–B–C projection cull, multi-edge graphs | **Deferred** — relation analysis may keep topology labels; **never** `COMPOSED` (`UNSUPPORTED` / non-executable) |

## Design authority

| Decision | Owner | Classification |
|----------|-------|----------------|
| Junction intent / peer edges | USER/AI | Design authority — no A–C auto-authorize |
| Level-2 pair freeze (size>2 → non-executable / UNSUPPORTED) | Java gate | GEOMETRY + HARD_CONSTRAINT |
| Trim / grants / occupancy / join after retention | Java | GEOMETRY + HARD_CONSTRAINT |
| Roof type / pitch / materials | USER/AI | Unchanged; fake `COMPOSED` banned |
| Authored arm footprints under shared host | USER/AI + aligner keep | GEOMETRY — not mass-template overwrite |

No parallel `RoofGenerator`. No new roof kinds. No `DESIGN_OVERRIDE`.

## Pipeline (frozen)

```
Pair-only Level-2 gate
  → VerifiedEdge seam cells only
  → Per-edge JunctionGrantIndex (snapshot → putOp → restore on abandon; no union re-grant)
  → Edge-bound cull (writer on that edge only; no global xz→winner)
  → Join from retained / prior analyze evidence (per-edge; no crossOverlapOk)
  → Shared occupancy txn + exclusive MemberBatch
  → Accepted patches ∪ seam 3D grants → per-roof registry
  → COMPOSED iff every required edge has join evidence
  → executedTopology from final writer footprints
```

## P0 closures (capability freeze)

| ID | Defect | Fix |
|----|--------|-----|
| P0-01 | Planner / EmitPass / raw **union** grants over whole roofs | Deleted whole-roof and MemberBatch union re-grants; `registerRawPeerOverlapGrants` removed; seam-only `EdgeGrantCells`; restore on abandon |
| P0-02 | Global `cullPlan` xz→winner culled non-edge writers | Per-edge cull maps; writer must be edge member |
| P0-03 | `classifyAfterRetention` tautology `ha>=hb \|\| hb>=ha` | Deleted; non VALLEY/RIDGE/COPLANAR → `INVALID_OR_UNKNOWN` |
| P0-04 | CROSS_GABLE→CROSS coercion; `executedTopology` from pre-compose surfaces | Coercion deleted; topology from final writer patches |
| P0-05 | `crossOverlapOk` COMPOSED bypass; group-wide join boolean | Deleted; **per-edge** join evidence |
| P0-06 | `anyComposed()` soft-omitted **any** roof shape | Soft-omit scoped via `isComposedRoof(componentId)` (+ continuity soft for composed seam) |

**Host-bind / aligner:** `alignRoofToMass` no longer replaces composition-arm dims/XZ with mass template; `RoofFoundationEmitSupport` clips `roof_region_mask` to authored/seated AABB (no expand-smaller-rect-to-host).

## Samples A / B / C

| Sample | Fixture | Asserts |
|--------|---------|---------|
| **A** L | Equal-eave ortho pair (two masses) | `COMPOSED` + topology L; seam band coverage; cull/footprint diff vs solo |
| **B** T | Bar + stem | `COMPOSED` + topology T; stem/bar section columns |
| **C** CROSS | Shared host, distinct arms | `COMPOSED` + executed CROSS; four arms W/E/S/N |

Negatives covered in FG / FinalGate: peer cell outside seam grant; 3-roof shared projection → UNSUPPORTED / non-executable; grant restore; OPEN_TO_SKY; independent roof not soft-omitted by sibling COMPOSED; audit isolation without flush-local clear masking; FG04 shared-projection A–C; FG09 occupancy/result/audit consistency (no `patches.size()>50` OR).

## FG01–FG12 / RC / RV

| Suite | Result |
|-------|--------|
| `RoofCompositionFinalGate02422Test` (FG + Samples A/B/C + negatives) | PASS |
| `RoofCompositionCorrectness02422C1Test` (RC + production L/T/CROSS) | PASS |
| `RoofJunctionExecution02422CTest` (RV, incl. order independence) | PASS |
| `ComplexBuildRetest.loggedJavaCompilerFailures` | PASS |
| `Live2221RegressionTest` / `Live2252RegressionTest` | PASS |
| `scripts/check_architecture.py` | PASS |
| `scripts/check_design_authority_invariants.py` | PASS |

## Design-authority audit

| Finding | File | Classification | Notes |
|---------|------|----------------|-------|
| Pair-only freeze | `RoofCompositionPlanner.detectGroups/compose` | HARD_CONSTRAINT | 3+ never COMPOSED |
| Seam-only grants | Planner / EmitPass / `JunctionGrantIndex` | HARD_CONSTRAINT | No whole-roof / raw union |
| Edge-bound trim | `RoofCompositionTrim` | GEOMETRY | |
| Honest COMPOSED / topology | Planner + Audit | GEOMETRY | No CROSS invent; final footprints |
| Scoped soft-omit | `ComponentPlanCompiler` | GEOMETRY diagnostics | Composed members only |
| Keep composition-arm footprint | `ComponentSatelliteAligner.alignRoofToMass` | GEOMETRY | Was mass-template overwrite |
| Keyword / preset / typology routers | — | — | None added |

**Verdict:** PASS (WARN: Level-3 multi-roof execution explicitly deferred; raw FALLBACK after UNSUPPORTED remains grant-gated and may hard-fail peer overwrite — honest, not fake success).

## Inventory

See `DESIGN_DECISION_INVENTORY.md` — Phase 02.4.2.2 Capability Freeze entries.

## Next

**Stop here.** Request Phase **02.4.2.3** (high/low abutment / courtyards / traditional multi-roof) explicitly when ready — do not start it from this freeze.
