# Phase 02.4.3-D.2 Delivery Report — Inter-Tier Architectural Organization & General Component Attachment

- **Baseline commit**: `cf3138aac860889712f27407dd7514878b4d80b0` (Phase 02.4.3-D.1, remote CI 4/4 PASS `#47744404503`)
- **Scope**: Task 0 closure (0.1–0.7), existing component audit (Task 1), `InterTierArchitecturalDomain` & `GeneralArchitecturalAttachmentExecutor` (Tasks 2–5), `ComponentLibrarySnapshot.captureFromStorage` bridge over `ComponentStorage` / `ComponentDefinition` (Task 6), Python/AI capability sync (Task 7), `IT01`–`IT16` production suite + 4 axonometric building renders (Task 8), and 5-fingerprint exporter + full gate verification (Task 9).
- **Hard stop**: Stopped at Phase 02.4.3-D.2 (awaiting acceptance). Phase E has **not** started; legacy `RoofGenerator.generateDoubleEave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`).

---

## 1. Task 0 Production Closure (7 P1 Items from D.1 Review)

| Item | Closure Implementation | Production Evidence |
|---|---|---|
| **0.1 Unified 3D `ResolvedPenetrationDomain`** | Added `MultiTierRoofContract.ResolvedPenetrationDomain` capturing real `Footprint2D` + post-CSG `csg.voxels()` + finite `[minY..maxY]`. Consumed identically by `ComponentEmitPass.trimCollidingRoofOverhang` (excluding penetrating hosts from legacy AABB `foreignBodies`), `ComponentPlanCompiler` post-emit carving, 3D occlusion, and topology clipping. | `IT01` (L-shape concave cutout roof preserved), `IT02` (CSG `subtract` void preserved), `IT03` (finite-height upper host preserves roof above `maxY`). |
| **0.2 Topology Lineage & Buried-Junction Guard** | Added `sourceEdgeId` + `effectiveSourceEdgeId()` to `RoofTopology.RoofEdge`. `clipTopologyByPenetrationDomain` uses 12-step boundary bisection, emits unique `pen_trunc_<hostId>_<idx>` vertices, and inherits `sourceEdgeId`. `RoofRidgeComponentExecutor` and `RoofTopologyComponentExecutor` match `e.id()` AND `e.effectiveSourceEdgeId()`; `executeRidgeTerminals` skips buried `pen_trunc_*` vertices. | `IT04`: off-center host splits `main_ridge` into `main_ridge_p0` + `main_ridge_p1`; authored `target_edges=["main_ridge"]` executes on both surviving segments while placing zero `ridge_terminal` blocks on buried `pen_trunc_*` vertices. |
| **0.3 Building-Level Connected Tier Groups & 1:N Branching** | `MultiTierRoofContract.resolveLayoutDomains` partitions hosts/roofs into connected building components via Union-Find (so independent towers never conflict on global `roof_tier_order`) and tracks `upperHostsByHost` as a 1:N multi-value adjacency map with 3-color DFS cycle detection. | `IT05` (two independent 2-tier towers each with `tier_order=1,2` compile cleanly), `IT06` (single podium penetrated by `m_tow_w` and `m_tow_e`). |
| **0.4 Validated Structural Host Penetration & `upper_host_ids`** | `ComponentPlanCompiler` builds `hostDomainsById` strictly from `MassComponentKinds.isCirculationMass(c)`, rejecting decorative/non-mass components (`DECOR_DETAIL`), hosts strictly below the roof, or non-intersecting hosts with `E_ROOF_TIER_INVALID`. Added `upper_host_ids` list parameter. | `IT06` (`upper_host_ids=["m_tow_w","m_tow_e"]`), `IT07` (`DECOR_DETAIL` rejected with `E_ROOF_TIER_INVALID`). |
| **0.5 Per-Claim-Layer Shared-Edge Authority** | `ComponentPlanCompiler.arbitrateSharedEdgeAuthority` arbitrates `roof_ridge_components` and `roof_topology_components` as independent claim layers with exact AND target matching so compatible ridge + sweep/trim layers coexist cleanly while same-layer equal-priority conflicts still emit `E_ROOF_COMPONENT_CONFLICT`. | `IT13`: `roof_ridge_components` (`main_ridge`) and `roof_topology_components` (`edge_sweep`) on a shared composite intersection edge coexist without false conflict. |
| **0.6 Final-Facing `supportsRotation=false` Enforcement** | `RoofTopologyComponentExecutor` checks `!supportsRotation()` against the **final computed `facing != Direction.NORTH`** (catching auto-oriented edges even when `rotation_steps == 0`), rejecting with `E_ROOF_COMPONENT_UNSUPPORTED`. | `IT14`: non-rotatable asset on an east/west auto-oriented edge is rejected with `E_ROOF_COMPONENT_UNSUPPORTED`. |
| **0.7 Iterative Fixed-Point Sweep Rollback Verification** | `RoofTopologyComponentExecutor.executeEdgeSweep` re-verifies support for remaining sweep segments in a fixed-point loop after any rollback so no surviving segment depends on a rolled-back voxel, while preserving pre-existing shared corners. | `DT11` (shared corner preserved) + `IT11` / `IT13` continuous sweeps. |

---

## 2. Existing Component Audit & Inter-Tier Attachment Architecture (Tasks 1–7)

- **Task 1 — Existing Component Audit**: Verified the 21 registered `ComponentGenerator`s under `src/main/java/com/formacraft/common/generation/component/impl/` (`MASS_MAIN`, `ROOF`, `FACADE_WINDOWS`, `ENTRANCE`, `FOUNDATION`, `DECOR_DETAIL`, `STRUCTURE`, etc.; `COLUMN`/`BEAM`/`FLOOR`/`WINDOW`/`RAILING` are **not** standalone registered `ComponentGenerator`s) and audited `ComponentStorage` (`loadCatalog`, `loadComponent`, `saveComponent`, `setGlobalComponentDirOverrideForTest`) + `ComponentDefinition` (`size.w/h/d`, `blocks`, `allowed_facing`, `sourceOrigin`).
- **Tasks 2–5 — `InterTierArchitecturalDomain` & `GeneralArchitecturalAttachmentExecutor`**:
  - Added `InterTierArchitecturalDomain` (`ROOF_HOST_JUNCTION`, `TERRACE_EDGE`, `HOST_WALL_BAND`, `UNDER_EAVE_RING`, `INTER_TIER_SPAN`) derived from compiled host/roof geometry and `ResolvedPenetrationDomain`.
  - Added `GeneralArchitecturalAttachmentExecutor` executing explicitly authored `inter_tier_attachments` (`colonnade`, `beam_ring`, `junction_molding`, `terrace_railing`, `wall_cornice`, `under_eave_array`) with real `RoofComponentSupportUtil` 6-neighbor physical attachment validation.
  - Zero unauthorized injection when `inter_tier_attachments` is omitted (`IT16`), zero cultural keyword triggers, and open inter-tier galleries / setback terraces / `FACADE_WINDOWS` preserved (`IT08`–`IT12`).
- **Task 6 — `ComponentStorage` → `ComponentLibrarySnapshot` Bridge**: Added `ComponentLibrarySnapshot.captureFromStorage(Path, UUID)`, `withCapturedComponentDefinitions`, and `freezeComponentDefinition` converting live player-captured `ComponentDefinition`s into immutable `ExecutableAsset` entries with `executionFingerprint` and built-in ID collision rejection, executed through `ComponentPlanCompiler.withLibrarySnapshot(...)` (`IT15`).
- **Task 7 — Python/AI Contract Sync**: Synced `upper_host_ids` and `inter_tier_attachments` validation, `AI_PLANNED` provenance preservation, prompt guidance (zero cultural keyword triggers), and Java/Python parity fixtures across `python_backend/app/models/roof_profile.py`, `python_backend/app/services/llm_plan_normalization.py`, `python_backend/app/services/llm_plan_system_prompt.py`, and `src/test/resources/fixtures/roof_profile_parity_fixtures.json`.

---

## 3. Production Evidence & Building Renders (Tasks 8–9)

- **New D.2 Production Suite (`InterTierProductionD2Test`)**: **16/16 PASS** (`IT01`–`IT16`), exported to [inter-tier-d2-evidence.json](samples/phase_02_4_3_d_2/inter-tier-d2-evidence.json).
- **Phase D.2 Axonometric Building Renders** (in `docs/architecture/samples/phase_02_4_3_d_2/`):
  - `it01_lshape_upper_host.png` (`1,810` voxels — L-shape upper host penetrating lower HIP roof with concave corner roof preserved)
  - `it04_off_center_split_ridge.png` (`1,310` voxels — off-center upper host splitting `main_ridge` while preserving ridge lineage and omitting buried `pen_trunc_*` terminals)
  - `it08_double_tier_pavilion.png` (`1,205` voxels — double-tier pavilion with open inter-tier `colonnade` + connected `beam_ring`)
  - `it12_three_tier_under_eave.png` (`2,095` voxels — 3-tier tower with `under_eave_array` multi-block asset array)
- **Historical Frozen Regression (`regression-comparison.json`)**:
  - `phase_02_4_2_5_b`: **18/18 identical**
  - `phase_02_4_3_b_0`: **35/35 identical**
  - `phase_02_4_3_b_1`: **45/45 identical**
  - `phase_02_4_3_d_1`: **66/66 identical** (0 diffs)
- **5 Distinct Exporter Fingerprints (`verification.json`, `schemaVersion: "1.1"`)**:
  - `sourceFingerprint`: `bce1fd9d0ed5afb20f06a1b05ad75a0d182c0b0b07a12a1038a60697ac9adcbe`
  - `evidenceInputFingerprint`: `e36580442d4e9c7123a50db6fb81f39faab20b3de76e501c0815f2bd93d67514`
  - `rendererFingerprint`: `88df9f9d8393b87afc29abf39057b2ff1717daf87b7f802606bd96ac5c1372cd`
  - `manifestFingerprint`: `2b03519de0bafbca2f45010852466f1159eb2e568bac81766b94eee05648c35f`
  - `canonicalFinalGeometryFingerprint`: `dca158f01a423e13ecfacc6d08b5fd067195f5a36ec1c757e252b4cdca11f95d`
  - `workingTreeUncommitted`: `true` (at export time prior to commit)

---

## 4. Executed Verification Gates & Honest Disclosure

| Verification Gate | Result |
|---|---|
| 22 Java roof/component/multi-tier/historical/regression suites (`--rerun-tasks`, incl. `IT01`–`IT16`, `DT01`–`DT16`, `MT01`–`MT12`, `ComplexBuildRetest`, `Live2252RegressionTest`, and all 11 historical sample writers) | **PASS (0 failures, 0 errors)** |
| `./gradlew userStylePackTest --rerun-tasks` | **PASS** |
| Python `pytest python_backend/tests/test_roof_profile_b1.py` | **32/32 PASS** |
| 11 Architecture Gate scripts (`scripts/check_*.py`) | **11/11 PASS (0 violations)** |
| 7/7 Quality Gate (`py python_backend/eval/ci_gate.py`, incl. `[6/7] constraint_parity`) | **7/7 PASS** |
| `py scripts/export_composite_roof_evidence.py --phase d2` | **PASS (66/66 historical identical + 4 D.2 building renders)** |

**Not executed in this environment** (explicitly recorded in `verification.json`):
1. Live in-game Minecraft client/server visual screenshot session.
2. Live online LLM API generation evaluation.
