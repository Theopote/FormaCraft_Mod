# Phase 02.4.3-D.1 Delivery Report — Independent Multi-Tier Roof & Double-Eave Production

- **Baseline commit**: `3ab1b69bb87f0c94bb7b98831260d81f20214a77` (Phase 02.4.3-D.0, remote CI 4/4 PASS `#47675779116`)
- **Scope**: Task 0 production closure (0.1–0.6), building-level `ResolvedMultiTierLayout` (Task 1), real upper-host inter-tier penetration & annular lower-eave geometry (Tasks 2 & 4), independent 2-tier & 3-tier roof generation with per-tier component execution & inter-tier space preservation (Tasks 3, 5, 6), AI capability sync (Task 7), `DT01`–`DT16` production evidence + 2-tier/3-tier building renders (Task 8), and 5-fingerprint exporter + full gate verification (Task 9).
- **Hard stop**: Stopped at Phase 02.4.3-D.1 (awaiting acceptance). Phase D.2 (automatic inter-tier detail orchestration) has **not** started; legacy `RoofGenerator.generateDoubleEave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`).

---

## 1. Task 0 Production Closure (7 P1 Items from D.0 Review)

| Item | Closure Implementation | Production Evidence |
|---|---|---|
| **0.1 Three-Dimensional Occlusion** | `ComponentPlanCompiler` precomputes per-roof 3D `[minY, maxY]` and per-column `[colMinY, colMaxY]` bounds. Vertically disjoint stacked/independent tiers and non-sibling vertically separated roofs (`otherMinY > roofActualMaxY + 2` over intact lower columns) no longer project onto lower roofs, while clipped wing abutment occlusion (`FB01`, `oct18_evening_4`) is preserved. | `MT03` lower-roof `occludedColumnCount`: `169 → 0`; `DT01`: `occludedColumnCount == 0`, both lower & upper `eave_trim` + `hip_ridge` execute cleanly. |
| **0.2 Unified Support Ownership** | Tightened `RoofComponentSupportUtil.SupportOwnershipScope.allows` to reject same-host sibling `ROOF` writers unless explicitly listed in `allowedOwnerIds` (retaining same-host structural `MASS_MAIN`/walls/floors). Wired `SupportOwnershipScope` into **both** `RoofRidgeComponentExecutor` and `RoofTopologyComponentExecutor`. | `DT02`: sibling same-host `ROOF` rejected (`allows=false`); `RoofRidgeComponentExecutor` rejects foreign-owned support cell with `foreign_support_owner`. |
| **0.3 Shared Component Authority** | `ComponentPlanCompiler.arbitrateSharedEdgeAuthority` now normalizes all consumed `RoofRidgeComponentContract.Spec` fields (`role`, `material`, `capMaterial`, `width`, `widthAuthored`, `height`, `profile`, `placementMode`, `spacing`, `endStyle`, `strictAttachment`), computes authority rank strictly from the matched parameter source(s), and passes `suppressedEdges` to **both** `RoofRidgeComponentExecutor` and `RoofTopologyComponentExecutor`. | `DT12`: identical `role` + `material` with differing `height` (1 vs 2) fails with `E_ROOF_COMPONENT_CONFLICT`; per-source `USER_EXPLICIT` on `roof_ridge_components` resolves cleanly even when peer has `USER_EXPLICIT` on unrelated `roof_topology_components`. |
| **0.4 Intersection Completion Gate** | Moved the `roofIncomplete` (`E_ROOF_INTERSECTION_INCOMPLETE`) gate **before** both `RoofRidgeComponentExecutor` and `RoofTopologyComponentExecutor`. Added `CompositeRoofIntersectionSolver.solveGroup(..., int maxCompileSamples)` and `ComponentPlanCompiler.withIntersectionSampleBudget(...)` for real end-to-end budget-exhaustion testing. | `DT13`: real `ComponentPlanCompiler.withIntersectionSampleBudget(10, ...)` triggers `CompletionStatus.PARTIAL_BUDGET_REACHED` and blocks both `roof_ridge_components` and `roof_topology_components` with `E_ROOF_INTERSECTION_INCOMPLETE`. |
| **0.5 Transactional Sweep Rollback** | `RoofTopologyComponentExecutor.executeEdgeSweep` records newly inserted keys (`createdKeys`) per segment separately from per-lane keys (`laneKeys`), rolling back only `createdKeys` atomically across all lanes and keeping per-spec `voxelEvidence` synchronized. | `DT11`: isolated 1-block debris on `e_broken` is rolled back (`(0,6,4)` removed) while the pre-existing shared corner `(0,6,0)` owned by `e_good` survives untouched. |
| **0.6 Executable Asset Snapshot Fidelity** | `ComponentLibrarySnapshot.AssetCatalogEntry` separates `geometryFingerprint` (blocks + size) from `executionFingerprint` (metadata + `supportsRotation`/`supportsMirror` + `materialVariables` + `source` + `executable` + `geometryFingerprint`), rejects player-vs-builtin ID collisions, and forces metadata-only entries to `executable=false`. `RoofTopologyComponentExecutor` enforces `supportsRotation` and `supportsMirror` (`E_ROOF_COMPONENT_UNSUPPORTED`). | `DT15`: distinct `executionFingerprint`, builtin collision throws `IllegalArgumentException`, metadata-only entry forced non-executable, unsupported `rotation_steps=1` and `mirror_x=true` rejected with `E_ROOF_COMPONENT_UNSUPPORTED`. |
| **0.7 5-Fingerprint Exporter Integrity** | Upgraded `scripts/export_composite_roof_evidence.py --phase d1` to compute 5 distinct fingerprints (`sourceFingerprint`, `evidenceInputFingerprint`, `rendererFingerprint`, `manifestFingerprint`, `canonicalFinalGeometryFingerprint`) plus `exportCommit` and `workingTreeUncommitted`. | `docs/architecture/samples/phase_02_4_3_d_1/verification.json` (all 5 hashes verified distinct). |

---

## 2. Multi-Tier Architecture & Production Capabilities (Tasks 1–7)

- **Building-Level `ResolvedMultiTierLayout` (Task 1)**: `MultiTierRoofContract.resolveLayout(roofs, hostBoundsById)` runs before per-roof topology binding and composite intersection, rejecting inverted `roof_tier_order` vs actual elevation, missing/unknown `upper_host_id`, self-referencing or cyclic `upper_host_id`, `PENETRATED_BY_UPPER_HOST` without `upper_host_id`, `INDEPENDENT` with `upper_host_id` (`E_ROOF_TIER_INVALID`), and vertically overlapping `STACKED` roofs in shared XZ (`E_ROOF_GEOMETRY_CONFLICT`) (`DT14`).
- **Real Inter-Tier Penetration & Annular Lower Eaves (Tasks 2 & 4)**: `ComponentEmitPass.trimCollidingRoofOverhang` and `ComponentPlanCompiler` carve lower-roof patches inside an authorized penetrating `upper_host_id`'s XZ footprint (both perimeter and hollow interior, centered or off-center) **without** requiring `plan_type="courtyard"`. `MultiTierRoofContract.clipTopologyByExclusionBox` clips lower-tier edges via exact Liang-Barsky ray-AABB intersection, removing completely buried main ridges (`DT03`), preserving exposed off-center ridge segments (`DT04`), and terminating clipped hip/main ridges in `TRUNCATED_END` vertices while keeping outer eaves intact. `TierEnvelope.penetratedByHostIds` records only verified, actually overlapping hosts.
- **Independent 2-Tier & 3-Tier Generation, Per-Tier Components & Open Inter-Tier Spaces (Tasks 3, 5, 6)**: Independent `HIP`, `GABLE`, `XIESHAN`, and `PYRAMID` tiers with independent `roof_slope_profile`, `corner_lift`, materials, and per-tier `roof_ridge_components` / `roof_topology_components` compile cleanly (`DT05`, `DT06`, `DT07`, `DT09`, `DT10`), preserving explicit inter-tier `protected_spaces` and setback terraces without unconditional wall fill (`DT08`).
- **AI Capability Integration (Task 7)**: Synced verified D.1 independent multi-tier composition (zero cultural keyword triggers; bare single roofs omit tier keys) to `python_backend/app/models/roof_profile.py`, `python_backend/app/services/llm_plan_normalization.py` (`AI_PLANNED` provenance for `roof_tier_*` / `upper_host_id`), `python_backend/app/services/llm_plan_system_prompt.py`, and `src/test/resources/fixtures/roof_profile_parity_fixtures.json`.

---

## 3. Production Evidence & 2-Tier / 3-Tier Renders (Tasks 8–9)

- **New D.1 Production Suite (`MultiTierProductionD1Test`)**: **16/16 PASS** (`DT01`–`DT16`), exported to [multi-tier-d1-evidence.json](samples/phase_02_4_3_d_1/multi-tier-d1-evidence.json).
- **Multi-Tier Axonometric Building Renders** (in `docs/architecture/samples/phase_02_4_3_d_1/`):
  - `dt03_double_eave_hip.png` (`1,570` voxels — centered double-eave HIP penetration without `plan_type="courtyard"`)
  - `dt05_two_tier_double_hip.png` (`1,786` voxels — 2-tier double-HIP building with per-tier ridges & eave trim)
  - `dt06_lower_hip_upper_xieshan.png` (`1,698` voxels — heterogeneous lower HIP + upper XIESHAN with gable infill)
  - `dt07_three_tier_tower.png` (`2,017` voxels — 3-tier independent tapering tower with tier-3 `apex_finial`)
- **Historical Frozen Regression (`regression-comparison.json`)**:
  - `phase_02_4_2_5_b`: **18/18 identical**
  - `phase_02_4_3_b_0`: **35/35 identical**
  - `phase_02_4_3_b_1`: **45/45 identical**
  - `phase_02_4_3_d_0`: **66/66 identical** (0 diffs)
- **5 Distinct Exporter Fingerprints (`verification.json`, `schemaVersion: "1.1"`)**:
  - `sourceFingerprint`: `884386d5d9914faae65a85c3064e4e82223bcf6e15a6cbbb1bb6a2d151121f58`
  - `evidenceInputFingerprint`: `e61231ab6820a60fc14b3e44407d5131f73211bc2ec0c814bac918518710c159`
  - `rendererFingerprint`: `073bebe8c6c65be3867eb2d660e7db6efc06f41856dcdd2b482b703d3ccb61d9`
  - `manifestFingerprint`: `2b03519de0bafbca2f45010852466f1159eb2e568bac81766b94eee05648c35f`
  - `canonicalFinalGeometryFingerprint`: `dca158f01a423e13ecfacc6d08b5fd067195f5a36ec1c757e252b4cdca11f95d`
  - `workingTreeUncommitted`: `true` (at export time prior to commit)

---

## 4. Executed Verification Gates & Honest Disclosure

| Verification Gate | Result |
|---|---|
| 19 Java roof/component/historical suites (`--rerun-tasks`, incl. `DT01`–`DT16`, `MT01`–`MT12`, `AF`, `AC`, `CI`, `CT`, `RF`, `RC`, `RG`, and all 11 historical sample writers) | **PASS (0 failures, 0 errors)** |
| `./gradlew userStylePackTest` | **PASS** |
| Python `pytest python_backend/tests/test_roof_profile_b1.py` | **32/32 PASS** |
| 11 Architecture Gate scripts (`scripts/check_*.py`) | **11/11 PASS (0 violations)** |
| 7/7 Quality Gate (`py python_backend/eval/ci_gate.py`, incl. `constraint_parity` `[6/7]`) | **7/7 PASS** |
| `py scripts/export_composite_roof_evidence.py --phase d1` | **PASS (66/66 historical identical + 4 multi-tier renders)** |

**Not executed in this environment** (explicitly recorded in `verification.json`):
1. Live in-game Minecraft client/server visual screenshot session.
2. Live online LLM API generation evaluation.
