# Phase 02.4.3-D.0 Delivery Report — Multi-Tier Roof Architecture & Component Execution Closure

## 1. Executive Summary
Phase **02.4.3-D.0** completes all five mandatory Task 0 execution-closure items from the C.4.1 review, upgrades `ComponentLibrarySnapshot` into a single-source-of-truth **immutable executable** asset snapshot (Task 1), audits all existing multi-tier / `double_eave` hooks (Task 2), and establishes the independent **Multi-Tier Roof Relationship & Vertical Envelope Contract** (Tasks 3–7) verified by 12 new production cases (**MT01–MT12**, Task 8) and a fixed versioned evidence schema (`schemaVersion: "1.0"`, Task 9).

No legacy `double_eave` generator was resurrected, no cultural keyword templates were added, and Phase D.1 (arbitrary full multi-tier / double-eave generation) was intentionally NOT started. All **66 historical production samples** remain **66/66 byte-identical** (`SHA-256`) to `phase_02_4_3_c_4_1`.

## 2. Task 0 — Mandatory Execution Closure

| Sub-Task | Root Cause Closed | Implementation & Verification |
|---|---|---|
| **0.1 Continuous Sweep Integrity** | `if (edgeOmitted == 0)` skipped connectivity checks on any edge with omitted cells (leaving 38 isolated 1-block dots in `AF03`); single-column `prevBaseByLane` missed 45° diagonal valley bridges (`AC10` `visual=3, physical=9`). | [RoofTopologyComponentExecutor.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/server/compiler/RoofTopologyComponentExecutor.java): tracks all columns from the previous sample for nearest-neighbor diagonal vertical bridging, validates every contiguous retained segment independently (never exempted by `edgeOmitted > 0`), and rolls back isolated 1-block fragments or broken segments in non-strict mode. `AF03` now forms a single continuous closed 12×30 ring (`visual=1`). |
| **0.2 Physical Support Ownership** | `RoofComponentSupportUtil.lookupExternalState` accepted any block in global `PatchOccupancyIndex` (allowing false support from unrelated buildings or another roof's decor); duplicate candidate coords were silently dropped. | [RoofComponentSupportUtil.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/server/compiler/RoofComponentSupportUtil.java): added `SupportOwnershipScope` (own roof + own host + authorized composite-intersecting/upper-host peers; rejects foreign decorative writers `ROOF_RIDGE_COMPONENT`/`ROOF_TOPOLOGY_COMPONENT`), intrinsic component count, and duplicate-position BlockState conflict rejection (`MT07`). |
| **0.3 Shared Design Authority** | Shared-edge arbitration covered only `roof_topology_components`, lost explicit `"none"` opt-out provenance, and depended on owner direction. | [ComponentPlanCompiler.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java) & `RoofTopologyComponentExecutor`: unified `roof_ridge_components` + `roof_topology_components` + explicit `"none"` opt-out (`USER_EXPLICIT > AI_PLANNED`, `E_ROOF_COMPONENT_CONFLICT` at equal priority) and added canonical world-sorted local frame on shared `intersection_` edges (`MT09`, `MT11`). |
| **0.4 Asset State Fidelity** | `AssetBlockTransform` skipped all `[...]` states; `slab_cap` skipped capability validation for bracketed states (allowing `minecraft:oak_log[axis=y]` + `profile=slab_cap`). | [AssetBlockTransform.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/common/component/transform/AssetBlockTransform.java), [RoofTopologyComponentContract.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/common/generation/component/util/RoofTopologyComponentContract.java), [roof_profile.py](file:///f:/development/formacraft-1.21.10/python_backend/app/models/roof_profile.py): asset-local `[...]` states transform natively unless explicitly world-locked; locked non-slab BlockStates under `profile=slab_cap` are rejected in both Java and Python (`MT08`, `ConstraintParityTest`). |
| **0.5 Partial Intersection Result** | Budget-exhausted partial intersections only logged a warning while allowing unverified component attachment. | [CompositeRoofIntersectionSolver.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/common/generation/component/util/CompositeRoofIntersectionSolver.java) & `ComponentPlanCompiler`: added `CompletionStatus` (`COMPLETE`/`PARTIAL_BUDGET_REACHED`/`FAILED`) and `incompleteRoofIds`; blocks unverified `roof_topology_components` on incomplete roofs with `E_ROOF_INTERSECTION_INCOMPLETE` (`MT10`). |

## 3. Task 1 — Immutable Executable Component Snapshot
- [ComponentLibrarySnapshot.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/server/asset/ComponentLibrarySnapshot.java) now freezes **both** catalog metadata (`AssetCatalogEntry`) **and** immutable block geometry (`ExecutableAsset` / `FrozenBlock`) in a cached built-in snapshot.
- `RoofTopologyComponentExecutor` reads **only** from `snapshot.findExecutable(assetId)` via `buildExecutableAssetCandidates(...)` — zero calls to mutable `AssetLibrary.getAsset(...)` during production compile.
- Pre-captured player assets can be injected deterministically via `ComponentLibrarySnapshot.withPlayerExecutableAssets(...)` + `ComponentPlanCompiler.withLibrarySnapshot(...)` (`MT08` compiles a player-captured asset absent from global `AssetLibrary`). Live per-player disk storage remains honestly unbound during pure compile (`playerDiskStorageBound=false`).

## 4. Task 2 — Existing Multi-Tier Architecture Audit

| Existing Mechanism | Classification | Status / Action in D.0 |
|---|---|---|
| `RoofGenerator.generateDoubleEave` (`double_eave` / `eave_tiers=2`) | Legacy single-generator visual overlay | **Kept frozen** for historical `TR07_double_eave` and gated as `UNSUPPORTED_DOUBLE_EAVE` in topology extraction. Not resurrected or expanded. |
| `CompositeRoofIntersectionSolver.RoofRelation` | True multi-roof relation classifier | **Reused & extended** with `INTER_TIER_PENETRATED` alongside `INDEPENDENT`, `STACKED_MULTI_TIER`, `COMPOSITE_INTERSECTING`, `HOST_OCCLUDED`, `COINCIDENT`. |
| `MASS_MAIN` CSG `masses` + `host_part_id` (`FB02_same_host_levels`) | True same-host multi-level host geometry | **Reused** cleanly for same-host multi-tier roofs (`MT02`). |
| `ProtectedVoidIndex` (`protected_spaces`) | True inter-tier opening protection | **Reused** to protect explicit inter-tier galleries/atria without unconditional fill (`MT05`). |
| `RoofCompositionAudit` + `ComponentPlanCompiler` | Central post-compile audit & deferred roof execution | **Extended** with `MultiTierRoofContract` parsing, `TierEnvelope` telemetry, per-tier `SupportOwnershipScope`, and `independent_roof` / `stacked` subtraction opt-out. |

## 5. Tasks 3–8 — Multi-Tier Contract, Per-Tier Envelopes & Production Evidence (`MT01`–`MT12`)
- Added [MultiTierRoofContract.java](file:///f:/development/formacraft-1.21.10/src/main/java/com/formacraft/common/generation/component/util/MultiTierRoofContract.java) (`roof_tier_id`, `roof_tier_order`, `roof_tier_relation`, `upper_host_id`, `TierEnvelope`) and synced strict validation to Python [roof_profile.py](file:///f:/development/formacraft-1.21.10/python_backend/app/models/roof_profile.py) and shared [roof_profile_parity_fixtures.json](file:///f:/development/formacraft-1.21.10/src/test/resources/fixtures/roof_profile_parity_fixtures.json) (without exposing unfinished D.1 generation to the LLM prompt).
- Added [MultiTierRoofD0Test.java](file:///f:/development/formacraft-1.21.10/src/test/java/com/formacraft/server/compiler/MultiTierRoofD0Test.java) covering all 12 cases (`MT01`–`MT12`) and exporting `multi-tier-d0-evidence.json`.
- Fixed versioned `verification.json` (`schemaVersion: "1.0"`) and `regression-comparison.json` generation inside [export_composite_roof_evidence.py](file:///f:/development/formacraft-1.21.10/scripts/export_composite_roof_evidence.py) (`--phase d0`).

## 6. Supported vs. Unsupported Scope (D.0 Boundary)
- **Supported in D.0**: Independent vertically stacked multi-tier roofs (`MT01`, `MT03`, `MT06`), same-host CSG multi-elevation roofs (`MT02`), annular lower tier wrapped around a penetrating upper `MASS_MAIN` host (`MT04`), explicit inter-tier `protected_spaces` (`MT05`), per-tier topology + `SupportOwnershipScope` (`MT07`), executable immutable `ComponentLibrarySnapshot` (`MT08`), unified shared-edge authority (`MT09`), partial-intersection safety gate (`MT10`), and order-swap determinism (`MT11`).
- **Deferred to Phase D.1 (NOT implemented in D.0)**: Arbitrary automatic N-tier / double-eave generation, automatic inter-tier column/bracket framing, live per-player disk storage session binding, and LLM prompt activation for multi-tier roof authoring.

## 7. Verification Results & Honest Disclosure
- **Java Roof & Component Suites** (all 11 historical writers + `C.2.1`/`C.3.1`/`C.4`/`C.4.1`/`D.0` `MT01`–`MT12`): **PASS** (`0 failures / 0 errors`).
- **Historical Frozen Baselines**: **66/66 byte-identical** (`18/18` vs `02.4.2.5-b`, `35/35` vs `B.0`, `45/45` vs `B.1`, `66/66` vs `C.4.1`).
- **Architecture Gate (all 11 scripts from `.github/workflows/build.yml`)**: **11/11 PASS**.
- **Python Roof Profile & Multi-Tier Parity (`test_roof_profile_b1.py`)**: **32/32 PASS**.
- **Quality Gate (`py python_backend/eval/ci_gate.py`)**: **7/7 PASS** (verified in D.0 final run, including `constraintParityTest` with all D.0 fixtures).
- **Not Executed (honest disclosure)**:
  - Live in-game Minecraft client/server visual screenshot session (JVM registry + `VoxelShape` verification only).
  - Live online LLM API generation evaluation.
