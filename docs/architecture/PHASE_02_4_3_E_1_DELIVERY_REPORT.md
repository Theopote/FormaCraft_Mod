# Phase 02.4.3-E.1 Delivery Report — E.0 Production Closure, Bounded Geometry Feedback & LLM Evaluation Harness

- **Phase**: `02.4.3-E.1`
- **Baseline**: `6e34c241f5f50af1878a9221d5e5fe88954d999f` (`master`, remote CI `#47885561605` PASS)
- **Scope**: Close all 6 mandatory E.0 production-chain items (`Task 0.1–0.6`), implement bounded LLM geometry feedback (`GeometryFeedbackGuard`, `Task 1`), build the 48-case open-ended natural-language architectural evaluation dataset and hard-gated evaluation harness (`Tasks 2–7`), verify end-to-end with `EI01–EI16` (`LiveLlmFeedbackE1Test`), and export 5-fingerprint + non-null per-render evidence (`phase_02_4_3_e_1`).
- **Scope Guard**: Stopped at Phase `02.4.3-E.1` awaiting acceptance. Phase `E.2` (live Minecraft visual verification) was NOT started; legacy `RoofGenerator.generateDoubleEave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`); zero cultural keyword triggers or fixed style templates were introduced.

---

## 1. Honest Execution Disclosure (Offline vs Live Online)

> [!IMPORTANT]
> **What WAS executed in this environment**:
> - All Java unit & production integration suites (`EI01–EI16`, `EA01–EA16`, `IT01–IT16`, `DT01–DT16`, `MT01–MT12`, `GenerationCapabilityCatalogTest`, `ConstraintParityTest`, `AssemblyPlanPromoterTest`, and all 11 historical sample writers) via Gradle `--rerun-tasks`.
> - Offline replay of the E.1 evaluation harness (`py python_backend/eval/e1_live_llm_eval.py --mode offline-replay`) covering the 12 smoke cases from the 48-case natural-language dataset, producing [e1-offline-replay-report.json](samples/phase_02_4_3_e_1/e1-offline-replay-report.json) with `execution_mode = "OFFLINE_REPLAY"` and `live_online_executed = false`.
> - Python unit tests (`pytest`: 37/37 PASS), all 11 Architecture Gate scripts (`11/11` PASS), and the 7/7 Quality Gate (`python_backend/eval/ci_gate.py`).
>
> **What was NOT executed in this environment**:
> - **Live online LLM API calls** (`--mode smoke` / `--mode full` against a hosted LLM endpoint): no live LLM API key is configured in this offline workspace. No online pass rate, token usage, or live LLM quality score is claimed or fabricated.
> - **Live Minecraft client/server visual session** (belongs to Phase `E.2`).

---

## 2. Task 0 (0.1–0.6) — Mandatory E.0 Production Closure

| Task | Item | Implementation Summary | Verified By |
|---|---|---|---|
| **0.1** | Captured player component coordinate identity | `ComponentLibrarySnapshot.freezeComponentDefinition` preserves `(be.dx, be.dy, be.dz)` verbatim with `anchor="ORIGIN"` (no double `-adx/-ady/-adz` subtraction), matching `ComponentDefinitionCompiler` 100% across all 4 facings (`NORTH`/`EAST`/`SOUTH`/`WEST`). | `EI01`, updated `EA08` |
| **0.2** | Single request-level frozen snapshot across AI → compile → repair | `BuildRequestProcessor` captures `ComponentLibrarySnapshot` ONCE before prompt enrichment (`captureSessionSnapshotForPlayer`), derives the compact AI catalog (`size`, `anchor`, `allowed_facing`, `mirror`, `sockets`, `executionFingerprint`) directly from that snapshot (`BuildPromptContextEnricher.catalogSummaryFromSnapshot`), and forwards the same snapshot to `LlmPlanPreviewBuilder.scheduleBuildPreview(..., gateTicket, requestSnapshot)` → async worker compile → bounded repair. Mid-planning disk edits cannot alter compilation. | `EI02`, `EI03` |
| **0.3** | Machine-readable runtime capability catalog | Added `"architectural_capabilities"` (8 entries with honest `SUPPORTED` / `PARTIAL` / `UNSUPPORTED` status and `diagnostic_codes`) to `GenerationCapabilityCatalog.java` and regenerated [generation_capability_catalog.json](../../src/main/resources/assets/formacraft/generation_capability_catalog.json) via `./gradlew exportGenerationCapabilityCatalog`. | `EI04`, `GenerationCapabilityCatalogTest` |
| **0.4** | Local-tangent `UNDER_EAVE` normals, `INNER` courtyard eaves, clipped-eave honesty & `target_roof_id`/`target_sides` | Replaced roof-centroid `UNDER_EAVE` normals with local-tangent + `ResolvedRoofSurface`/voxel probing; detected `INNER` courtyard loops; required real compiled roof voxels (`actualMinY != null`, so clipped eaves emit 0 false domains); synced `target_roof_id` / `target_sides` across Java `InterTierArchitecturalDomain`, Python `roof_profile.py`, and JSON Schema. | `EI05`, `EI06`, `ConstraintParityTest` |
| **0.5** | 6-neighbor voxel BFS connectivity in `executeContinuousDomainSweep` | Upgraded `GeneralArchitecturalAttachmentExecutor.executeContinuousDomainSweep` with 6-neighbor voxel connectivity (`isSegmentSixNeighborConnected`) and transactional `createdKeys` rollback. | `EI07` |
| **0.6** | `PreviewMeta`/`PreviewSnapshot` `snapshotFingerprint` enforcement & non-null render fingerprints | Added `snapshotFingerprint` to `PreviewMeta` and `PreviewSnapshot` enforced by `PreviewStorage.matchesMeta` (stale/cancelled/mismatched previews rejected); fixed `scripts/export_composite_roof_evidence.py` so all 4 building renders record non-null `canonicalFinalGeometryFingerprint`. | `EI08`, `EI15`, `verification.json` |

---

## 3. Task 1 — Bounded LLM Geometry Feedback (`GeometryFeedbackGuard`)

- Added [GeometryFeedbackGuard.java](../../src/main/java/com/formacraft/server/compiler/GeometryFeedbackGuard.java) and wired it into [LlmPlanPreviewBuilder.java](../../src/main/java/com/formacraft/server/compiler/LlmPlanPreviewBuilder.java):
  - **Bounded attempts**: `MAX_REPAIR_ATTEMPTS = 1` (`canRequestRepair(attemptIndex)` returns `false` for `attemptIndex >= 1`).
  - **Structured prompt payload**: `FeedbackContext.toPromptPayload()` exports failing `diagnostic_codes`, affected `component_ids`, `locked_user_constraints`, and `snapshot_fingerprint` without exposing raw internal compiler dumps.
  - **Design authority protection**: `validateRepairCandidate(original, candidate, feedback)` rejects any repair that mutates `USER_EXPLICIT`-locked constraints (`locked_user_constraint_mutated:<comp>.<key>`) or alters unrelated components (`unrelated_component_modified:<comp>`).
  - **Verified by**: `EI09–EI12` (`E_ROOF_TIER_INVALID` repair compiles cleanly to `2,533` voxels; locked `r_lower.roof_block` mutation blocked; unrelated `m_lower` edit blocked; `maxAttemptsEnforced = true`).

---

## 4. Tasks 2–7 — 48-Case Architectural Evaluation Dataset & Harness

- **Dataset**: [e1_architectural_eval_dataset.json](../../python_backend/eval/e1_architectural_eval_dataset.json)
  - 48 pure natural-language prompts (`L1–L4` × 12 cases; 12 marked `smoke: true`), zero raw JSON snippets, zero cultural keyword routing.
  - Covers modern residences, L-shape/courtyard massing, independent multi-tier pavilions/towers, cathedrals/halls, player component library usage, explicit omissions (`no windows`, `flat roof`), and `USER_EXPLICIT` repair preservation.
- **Harness**: [e1_live_llm_eval.py](../../python_backend/eval/e1_live_llm_eval.py)
  - Supports `--mode offline-replay | smoke | full`, `--max-requests`, `--max-cost-usd`, and `--out`.
  - Records `prompt_version_sha` (`fa670cee97e7a3a3`) and `capability_catalog_sha` (`e3543fadc52b4223`).
  - Enforces hard-constraint gating: any hard failure (`A–I` taxonomy) withholds soft 100-point rubric score (`eligible = false`, `total_score = 0.0`).
  - **Offline replay output**: [e1-offline-replay-report.json](samples/phase_02_4_3_e_1/e1-offline-replay-report.json) (`execution_mode: "OFFLINE_REPLAY"`, `live_online_executed: false`, `dataset_total_cases: 48`, `evaluated_cases: 12`, deterministic demonstration of both hard-pass scoring and hard-gate withholding on unmet multi-tier stubs `L1_04`/`L2_01`/`L2_02`).
  - **Harness unit tests**: [test_e1_eval_harness.py](../../python_backend/tests/test_e1_eval_harness.py) (verified alongside `test_roof_profile_b1.py`: `37/37` PASS).

---

## 5. `EI01–EI16` Production Evidence & Verification Fingerprints

- **Java Evidence JSON**: [live-llm-feedback-e1-evidence.json](samples/phase_02_4_3_e_1/live-llm-feedback-e1-evidence.json)
  - `EI01`: `exactCoordinateIdentity = true`, `anchor = "ORIGIN"`, `checkedFacings = 4`.
  - `EI02`: `snapshotFingerprint = 1bb73a6fde4c59741a39ad5046092d4d9343f96dead132c003ed538c165622b7`, `catalogContainsAsset = true`, `emeraldPreserved = true`.
  - `EI03`: `snapshotFingerprint = 78b703da4b530154ede2cda928d06caffb7188123b75cfdede4ae89e86251af5`, `patchDigest = 5d73b81f4b00380e`.
  - `EI04`: `capabilityCount = 8` (`mass_csg`, `multi_tier_roof`, `inter_tier_attachments`, `facade_openings`, `circulation_stairs`, `player_asset_snapshot` = `SUPPORTED`; `multi_turn_partial_edit` = `PARTIAL`; `legacy_double_eave` = `UNSUPPORTED`).
  - `EI05`: `placedVoxels = 25`, `selectedEdgeIds = ["r0#under_eave#eave_south"]`.
  - `EI06`: `underEaveEdgesExtracted = 0` (clipped eave fabricates zero domains).
  - `EI07`: `placedVoxels = 48`, `segmentCount = 4` (6-neighbor voxel BFS verified).
  - `EI08`: `confirmMatched = true`, `structureDigest = 64381483cff7d9b8915e1f6221266ba89a6eb6612e44055e0a9e935fbd4b78cb`.
  - `EI09–EI12`: `diagnosticCode = E_ROOF_TIER_INVALID`, `repairedCompileVoxels = 2533`, `lockedConstraintProtected = locked_user_constraint_mutated:r_lower.roof_block`, `unrelatedScopeProtected = unrelated_component_modified:m_lower`, `maxAttemptsEnforced = true`.
  - `EI13`: `failureCode = E_ROOF_COMPONENT_UNATTACHABLE`.
  - `EI14`: `exists = true` (`python_backend/eval/e1_architectural_eval_dataset.json`).
  - `EI15`: `staleRejected = true`.
  - `EI16`: `patchHash = 0ee7bcc92c480c9b`, `domainEdgesExtracted = 0`.

- **Evidence Manifest & 5 Global Fingerprints** ([verification.json](samples/phase_02_4_3_e_1/verification.json)):
  - `sourceFingerprint`: `19e816ebd8b7ec4b243361aba90821a3228be4ea172e60a5037a305eb4f7d42b`
  - `evidenceInputFingerprint`: `f727ef8bbfe7879af840e4f74c2cdeaf2d9b3d9af8480785daef1bd0667afbf2`
  - `rendererFingerprint`: `90047e5d07b86d055c340a0124f9a4031df3e1a62b3ebedb6f6f4b53982f3494`
  - `manifestFingerprint`: `2b03519de0bafbca2f45010852466f1159eb2e568bac81766b94eee05648c35f`
  - `canonicalFinalGeometryFingerprint`: `dca158f01a423e13ecfacc6d08b5fd067195f5a36ec1c757e252b4cdca11f95d`
  - **4 Rendered Buildings (all non-null `canonicalFinalGeometryFingerprint`)**:
    - `ea01_lshape_terrace_railing.png`: `472` voxels, `dab4578648c1ae2ebd63b425beac6b5a052d163a005b4cedb3b940c7424e2a54`
    - `ea02_courtyard_dual_railing.png`: `658` voxels, `4f45653aadc8dd7eff70650348001cd9ee1e43811b7c592bdab92be16c276d42`
    - `ea04_under_eave_real_topology.png`: `926` voxels, `ab8a38fccf7221a5688d687ee97d09edaff67cb04078282ebab3756f103ab671`
    - `ea05_lshape_colonnade_beam.png`: `540` voxels, `93466c9683a0c992c3ad32deb2675afadee1bcbdf69a9a836eeb4d696377da48`
  - **Historical Freeze Identity**: `18/18` (`02.4.2.5-b`), `35/35` (`B.0`), `45/45` (`B.1`), `66/66` (`E.0`) byte-identical.

---

## 6. Executed Verification Gates

| Gate | Command / Scope | Result |
|---|---|---|
| Java E.1 + E.0 + D.2 + D.1 + D.0 + Parity + Catalog + 11 Sample Writers | `./gradlew test --rerun-tasks --tests ...` (19 test classes) | **PASS** (0 failures, 0 errors) |
| Evidence Export & Historical Freeze | `py scripts/export_composite_roof_evidence.py --phase e1` | **PASS** (66/66 identical; 5 distinct + 4 non-null render fingerprints) |
| Python Roof Profile & E.1 Harness | `py -m pytest python_backend/tests/test_roof_profile_b1.py python_backend/tests/test_e1_eval_harness.py -q` | **PASS** (37/37) |
| Offline Replay Eval | `py python_backend/eval/e1_live_llm_eval.py --mode offline-replay --out docs/architecture/samples/phase_02_4_3_e_1/e1-offline-replay-report.json` | **PASS** (`OFFLINE_REPLAY`) |
| Architecture Gates (11 scripts) | `scripts/check_*.py` (incl. `check_dead_code.py`, `check_unreachable_types.py`, `check_design_authority_invariants.py`, `check_active_docs.py`, `check_doc_dead_symbols.py`) | **PASS** (11/11) |
| Quality Gate (7/7) | `py python_backend/eval/ci_gate.py` | **PASS** (7/7) |

---

## 7. Design Authority & PR Summary Compliance

- **Design authority affected**: `ComponentLibrarySnapshot` / `BuildRequestProcessor` / `BuildPromptContextEnricher` / `LlmPlanPreviewBuilder` / `PreviewStorage` (request-level asset immutability & confirm fingerprint), `InterTierArchitecturalDomain` / `GeneralArchitecturalAttachmentExecutor` (local-tangent `UNDER_EAVE`, `INNER` loops, 6-neighbor BFS, `target_roof_id`/`target_sides`), `GeometryFeedbackGuard` (bounded repair preserving `USER_EXPLICIT` & scope), `GenerationCapabilityCatalog` (honest runtime capabilities).
- **New keywords/presets**: None. Zero cultural keyword routing or style templates added.
- **Inventory updated**: [DESIGN_DECISION_INVENTORY.md](DESIGN_DECISION_INVENTORY.md) updated with Phase `02.4.3-E.1` entries.
