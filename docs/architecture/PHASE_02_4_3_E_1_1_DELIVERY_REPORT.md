# Phase 02.4.3-E.1.1 Delivery Report — Real LLM Execution, Geometry Feedback & Evaluation Integrity

- **Phase**: `02.4.3-E.1.1`
- **Baseline**: `51c28000988a5b66bbcdc7b4bd9f4a452f35dd0d` (`master`, remote CI `#47977451181` PASS)
- **Scope**: Close all E.1 review findings (`Tasks 0–11`): real LLM evaluation runner & honest mode semantics, complete 48-key hard constraint registry, evidence-backed quality scoring provenance (deleting hardcoded 80-point scores), production general geometry feedback LLM repair integration (`OrchestratorClient` + `LlmPlanPreviewBuilder`), parameter-level `RepairAuthorization` safety, request-level snapshot closure across sync/async paths, atomic `PreviewStorage` confirm identity enforcement, limited geometry & runtime capability closure, and `EF01`–`EF16` acceptance tests.
- **Scope Guard**: Stopped at Phase `02.4.3-E.1.1` awaiting acceptance. Phase `E.2` (live Minecraft visual verification) was NOT started; legacy `RoofGenerator.generateDoubleEave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`); zero cultural keyword triggers, zero new style generators, and zero new roof types were added.

---

## 1. Five-Category Honest Evidence Separation (Task 11)

| Category | Executed? | Evidence & Scope |
|---|---|---|
| **1. Synthetic Harness Tests** (`SYNTHETIC_HARNESS_TEST`) | **YES** | `python_backend/tests/test_e1_eval_harness.py` (`EF03`, `EF04`, `EF05`): verifies fail-closed `NOT_EVALUATED` on unimplemented constraints, negative counterexamples (`L4_01`, `L1_09`, `L4_03`, `L2_05`), and absence of hardcoded 80-point scoring. Explicitly separated from `OFFLINE_REPLAY` and `LIVE_ONLINE`. |
| **2. Controllable Provider Production-Chain Integration Tests** | **YES** | Python `EF01`/`EF02` (controllable `provider_fn` exercising real `smoke`=12 / `full`=48 selection, request & USD cost budget, unknown model pricing `UNKNOWN_MODEL_PRICE`, and real `_normalize_llm_plan_output`) + Java `LiveFeedbackExecutionE11Test` (`EF07`–`EF15`, controllable `GeometryRepairTransport` exercising real `ComponentPlanCompiler` failure → `GeometryFeedbackGuard` → bounded 1-attempt repair → same-snapshot recompile). |
| **3. Saved Model-Response Offline Replay (`OFFLINE_REPLAY` + Real Java Compiler)** | **YES** | `e1_live_llm_eval.py --mode offline-replay --java-compile` replayed saved JSON responses from [e1_saved_responses.json](../../python_backend/eval/fixtures/e1_saved_responses.json) through real Python `_normalize_llm_plan_output` and the headless Java `ComponentPlanCompiler` bridge (`./gradlew compilePlanHeadless`): `L1_01` compiled to **989 real voxels** (`patch_digest=e00abc818f5e`, `hard=PASSED`, `AUTOMATIC_GEOMETRY=92.0`); `L4_01` and `L4_03` truthfully failed Java compile with `E_DESIGN_INCOMPLETE` (`voxels=0`, `hard=FAILED`, `quality=NOT_EVALUATED`). Report: [e11-offline-replay-report.json](samples/phase_02_4_3_e_1_1/e11-offline-replay-report.json). |
| **4. Live Online LLM API Calls (`LIVE_ONLINE`)** | **NO** | No live LLM API key is configured in this offline workspace. Running `--mode smoke` / `--mode full` without credentials returns `execution_mode = "NOT_EXECUTED"`, `live_online_executed = false`, `provider_calls = 0` without degrading to offline/synthetic replay. No online pass rate or live LLM quality score is claimed. |
| **5. Live Minecraft Client/Server Visual Verification** | **NO** | Belongs to Phase `E.2` (explicitly deferred). |

---

## 2. Task-by-Task Closure Summary (Tasks 0–9)

| Task | Deliverable | Key Files | Verified By |
|---|---|---|---|
| **Task 0** | Honest evaluation mode separation (`SYNTHETIC_HARNESS_TEST`, `OFFLINE_REPLAY`, `LIVE_ONLINE`, `NOT_EXECUTED`, `NOT_EVALUATED`); fixed `full` mode to select all 48 cases; tracked `planned_cases`, `executed_cases`, `provider_calls`; no silent degradation on missing credentials. | [e1_live_llm_eval.py](../../python_backend/eval/e1_live_llm_eval.py) | `EF01`, `EF02` |
| **Task 1** | Real LLM evaluation runner reusing `build_llm_plan_system_prompt`, `llm_client`, `_normalize_llm_plan_output`, `evaluate_capability`, and headless Java `ComponentPlanCompiler` bridge (`compilePlanHeadless` on Fabric Loom test classpath). Real `--max-requests` and `--max-cost-usd` budgets; unknown models emit `cost_usd=null`, `cost_status="UNKNOWN_MODEL_PRICE"`. | [e1_live_llm_eval.py](../../python_backend/eval/e1_live_llm_eval.py), [HeadlessPlanCompileCli.java](../../src/test/java/com/formacraft/server/compiler/HeadlessPlanCompileCli.java), [build.gradle](../../build.gradle) | `EF01`, `EF02`, `EF06`, `EF16` |
| **Task 2** | Complete 48-key `HARD_CONSTRAINT_CHECKERS` registry covering 100% of `e1_architectural_eval_dataset.json` hard constraints; unimplemented constraints fail-closed with `status="NOT_EVALUATED"`; separated `plan_level_assertions` and `final_geometry_assertions`. | [e1_live_llm_eval.py](../../python_backend/eval/e1_live_llm_eval.py) | `EF03`, `EF04` |
| **Task 3** | Deleted hardcoded 80-point (`w * 0.8`) scoring; explicit provenance (`AUTOMATIC_GEOMETRY`, `HUMAN_REVIEW`, `VISION_REVIEW`, `SYNTHETIC_TEST_SCORE`, `NOT_EVALUATED`); returns `NOT_EVALUATED` / `total_score=null` whenever hard constraints fail or real geometry/review evidence is absent. | [e1_live_llm_eval.py](../../python_backend/eval/e1_live_llm_eval.py) | `EF05`, `EF16` |
| **Task 4** | Real general geometry feedback repair wired from `LlmPlanPreviewBuilder.scheduleBuildPreview` → `OrchestratorClient.requestGeometryFeedbackRepair` (`/components/geometry-feedback/repair`) + `compileWithBoundedGeometryRepair(GeometryRepairTransport)`, sharing a single `repairAttemptsUsed` counter (`MAX_REPAIR_ATTEMPTS=1`) with flat-roof repair and reusing the exact frozen `ComponentLibrarySnapshot`. | [OrchestratorClient.java](../../src/main/java/com/formacraft/server/orchestrator/OrchestratorClient.java), [LlmPlanPreviewBuilder.java](../../src/main/java/com/formacraft/server/network/LlmPlanPreviewBuilder.java) | `EF07`, `EF08` |
| **Task 5** | Parameter-level `RepairAuthorization` (`allowComponentRemoval=false`, `allowComponentTypeChange=false`, `preserveUnrelatedFields=true`), plan-level invariance, duplicate-ID rejection, `design_sources` tamper protection, exact `failedComponentId`/`failedParam` emitted by `MultiTierRoofContract` → `CapabilityGap.details` (zero substring/last-component guessing), and truthful empty `succeededComponentIds` unless explicitly verified. | [GeometryFeedbackGuard.java](../../src/main/java/com/formacraft/server/compiler/GeometryFeedbackGuard.java), [MultiTierRoofContract.java](../../src/main/java/com/formacraft/common/generation/component/util/MultiTierRoofContract.java), [ComponentPlanCompiler.java](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java) | `EF09`, `EF10`, `EF11` |
| **Task 6** | Request-level `ComponentLibrarySnapshot` frozen once before sync/async branching in `scheduleBuildPreview`, forwarded through all `tryBuildPreview` / incremental / FBD paths; `BuildPromptContextEnricher` enforces server `requestSnapshot` as sole catalog authority (overwriting any pre-populated client summary). | [LlmPlanPreviewBuilder.java](../../src/main/java/com/formacraft/server/network/LlmPlanPreviewBuilder.java), [BuildPromptContextEnricher.java](../../src/main/java/com/formacraft/server/network/BuildPromptContextEnricher.java) | `EF12` |
| **Task 7** | Atomic `PreviewStorage.storeStructure(player, structure, snapshotFingerprint, requireSnapshotIdentity)` + `storeStructureAtomic` / `confirmAndConsumeAtomic` / `captureSnapshotByUuid`; AI previews require non-blank matching `snapshotFingerprint` (missing/mismatched/cancelled/replayed confirms rejected); explicit legacy compat path retains `requireSnapshotIdentity=false`. | [PreviewStorage.java](../../src/main/java/com/formacraft/server/preview/PreviewStorage.java), [LlmPlanPreviewBuilder.java](../../src/main/java/com/formacraft/server/network/LlmPlanPreviewBuilder.java) | `EF13` |
| **Task 8** | (8.1) Full BlockState + mirror fidelity verified (`oak_stairs` `facing`/`half`/`shape`, `oak_log` `axis`, `oak_trapdoor` `open`/`half`, mirror flip); (8.2) `InterTierArchitecturalDomain` accepts `EAVE` + `INNER_EAVE`, uses topological exterior BFS (`computeExteriorAirXz`) for arbitrary-width courtyards, and splits mid-clipped eaves into independent segments; (8.3) `GeneralArchitecturalAttachmentExecutor` enforces `strict_partial_sweep_failure` and real block-model contact (`RoofComponentSupportUtil.faceContactArea`, preserving horizontal auto-connecting fences/walls/panes); (8.4) `architectural_capabilities()` wired into `generation_capability.py` and `llm_plan_system_prompt.py`. | [InterTierArchitecturalDomain.java](../../src/main/java/com/formacraft/common/generation/component/util/InterTierArchitecturalDomain.java), [GeneralArchitecturalAttachmentExecutor.java](../../src/main/java/com/formacraft/server/compiler/GeneralArchitecturalAttachmentExecutor.java), [generation_capability.py](../../python_backend/app/services/generation_capability.py), [llm_plan_system_prompt.py](../../python_backend/app/services/llm_plan_system_prompt.py) | `EF14`, `EF15`, `EF06` |
| **Task 9** | Full traceable per-case evidence persisted in [e11-offline-replay-report.json](samples/phase_02_4_3_e_1_1/e11-offline-replay-report.json) and [live-feedback-e11-evidence.json](samples/phase_02_4_3_e_1_1/live-feedback-e11-evidence.json). | [e1_saved_responses.json](../../python_backend/eval/fixtures/e1_saved_responses.json) | `EF07`–`EF16` |

---

## 3. `EF01`–`EF16` Evidence Highlights

- **Java Evidence** ([live-feedback-e11-evidence.json](samples/phase_02_4_3_e_1_1/live-feedback-e11-evidence.json)):
  - `EF07`: `succeeded=true`, `providerCalls=1`, `failedComponentId="r_lower"`, `repairedPatches=2428`.
  - `EF08`: `providerCalls=1`, `finalGapCode="E_ROOF_TIER_INVALID"`.
  - `EF09`: `deleteRejected="component_removed:r_lower"`, `dimRejected="locked_user_constraint_mutated:r_lower.dimensions.width"`, `designSourcesRejected="design_sources_removed:r_lower"`, `duplicateRejected="duplicate_component_id:m_lower"`.
  - `EF10`: `styleRejected="plan_level_field_mutated:style_profile"`, `paramRejected="unauthorized_param_mutated:r_lower.params.roof_type"`.
  - `EF11`: `matchedRoof10="roof_10"`, `unverifiedSucceededCount=0`, `vagueCanRepair=false`.
  - `EF12`: `snapshotFingerprint="78b703da4b530154ede2cda928d06caffb7188123b75cfdede4ae89e86251af5"`, `catalogIncludesFingerprint=true`.
  - `EF13`: `validConsumed=true`, `missingIdentityRejected=true`, `mismatchRejected=true`, `cancelledRejected=true`.
  - `EF14`: `rotatedStairs="minecraft:oak_stairs[facing=south,half=top,shape=outer_left,waterlogged=false]"`, `rotatedLog="minecraft:oak_log[axis=z]"`, `rotatedTrapdoor="minecraft:oak_trapdoor[facing=east,half=top,open=true,powered=false,waterlogged=false]"`, `mirroredStairs="minecraft:oak_stairs[facing=west,half=top,shape=outer_right,waterlogged=false]"`.
  - `EF15`: `outerSouthSplitSegments=2`, `wideCourtyardInnerLoopKind="INNER"`.
- **Python & Headless-Java Replay Evidence** ([e11-offline-replay-report.json](samples/phase_02_4_3_e_1_1/e11-offline-replay-report.json)):
  - `prompt_version_sha="65b9f0caff3aab41"`, `capability_catalog_sha="e3543fadc52b4223"`, `architectural_capabilities_count=8`.
  - `L1_01`: real Java compile `989` voxels (`patch_digest=e00abc818f5e`), `hard_status="PASSED"`, `quality.scoring_source="AUTOMATIC_GEOMETRY"`, `quality.total_score=92.0`.
  - `L4_01` & `L4_03`: real Java compile `E_DESIGN_INCOMPLETE` (`0` voxels), `hard_status="FAILED"`, `quality.scoring_source="NOT_EVALUATED"`, `quality.total_score=null`.

---

## 4. Executed Verification Gates

| Gate | Command / Scope | Result |
|---|---|---|
| Java E.1.1 (`EF07`–`EF15`) | `./gradlew test --rerun-tasks --tests "com.formacraft.server.compiler.LiveFeedbackExecutionE11Test"` | **PASS** (9/9) |
| Java E.1 + E.0 + D.2 + D.1 + Parity + Catalog + Promoter | `./gradlew test --rerun-tasks --tests ...` (74 tests across 7 suites) | **PASS** (74/74) |
| Python E.1.1 (`EF01`–`EF06`, `EF16`) & Roof Profile | `py -m pytest python_backend/tests/test_roof_profile_b1.py python_backend/tests/test_e1_eval_harness.py -q` | **PASS** (39/39) |
| Saved-Response Offline Replay + Real Java Headless Compile Bridge | `py python_backend/eval/e1_live_llm_eval.py --mode offline-replay --java-compile --out docs/architecture/samples/phase_02_4_3_e_1_1/e11-offline-replay-report.json` | **PASS** (`OFFLINE_REPLAY`) |
| Architecture Gates (11 scripts) | `scripts/check_*.py` | **PASS** (11/11) |
| Quality Gate (7/7, incl. `:userStylePackTest` & `:constraintParityTest`) | `py python_backend/eval/ci_gate.py` | **PASS** (7/7) |

---

## 5. Design Authority & PR Summary Compliance

- **Design authority affected**: `GeometryFeedbackGuard` (parameter-level `RepairAuthorization`, no deletion/plan tampering/substring guess), `OrchestratorClient` & `LlmPlanPreviewBuilder` (shared 1-attempt bounded geometry repair & single request snapshot across sync/async), `BuildPromptContextEnricher` (server snapshot sole catalog authority), `PreviewStorage` (atomic `snapshotFingerprint` & mandatory AI preview identity), `InterTierArchitecturalDomain` & `GeneralArchitecturalAttachmentExecutor` (topological exterior BFS, mid-clipped eave split, strict partial sweep failure), `generation_capability.py` & `llm_plan_system_prompt.py` (runtime `architectural_capabilities`), `e1_live_llm_eval.py` (honest modes, 48-key hard constraint registry, evidence-backed quality provenance).
- **New keywords/presets**: None. Zero cultural keyword routing, zero new style generators, zero new roof types.
- **Inventory updated**: [DESIGN_DECISION_INVENTORY.md](DESIGN_DECISION_INVENTORY.md) updated with Phase `02.4.3-E.1.1` entries.
