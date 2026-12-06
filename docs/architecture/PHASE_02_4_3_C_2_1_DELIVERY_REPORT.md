# Phase 02.4.3-C.2.1 Delivery Report — Ridge Component Fidelity, Atomicity, AI Capability & C.1 Continuity Closure

- **Phase**: `02.4.3-C.2.1`
- **Baseline Commit**: `bb2f470e4103a53fd5dbd1c4c8e6bdf5f0f88669`
- **Scope Boundary**: Closes all C.2 physical fidelity, atomicity, contract parity, Python LLM capability integration, and remaining C.1 seam/eave continuity gaps. Does **not** start Phase C.3 (composite `CROSS_GABLE`/`XIESHAN`/L-HIP/courtyard ridge intersection topology) or Phase D (independent multi-tier roofs), and adds zero cultural style templates or keyword-based automatic ridge insertion.

---

## 1. Executive Summary

| Gate / Evidence Area | Result | Details |
|---|---|---|
| Java Roof Suite (18 classes + 4 extra evidence classes) | **PASS** | `0 failures / 0 errors` (including strengthened `RC01`–`RC12`, new `RF01`–`RF12`, `RG01`–`RG10`, and all 66 historical sample tests) |
| Java `constraintParityTest` & `userStylePackTest` | **PASS** | `201/201` parity tests pass including all shared `roof_ridge_components` Java↔Python fixtures |
| Python `pytest` (`test_roof_profile_b1.py`) | **PASS** | `31/31` passed (schema, normalization provenance, system prompt, shared parity fixtures) |
| Python Quality Gate (`ci_gate.py`) | **PASS** | `7/7` (`unittest`, `golden_scenarios` 115/115, `diversity_ci`, `diversity_negative`, `assembly_repair_negative`, `constraint_parity`, `shape_fixtures`) |
| Architecture Gate (all 7 scripts) | **PASS** | `check_architecture.py` (`0 known debt, 0 new`), `check_dead_code.py`, `check_unreachable_types.py`, `check_design_authority_invariants.py`, `check_generation_entrypoints.py`, `check_active_docs.py`, `check_banned_resurrect.py` |
| Historical Regression Freeze | **66 / 66 IDENTICAL** | `66/66` identical vs `phase_02_4_3_c_2` and `66/66` identical vs `phase_02_4_3_b_3_1` (`220` rendered PNGs + `manifest.json`) |

---

## 2. Task-by-Task Closure (Tasks 1–9)

### Task 1 — Physical Attachment Fidelity (`RoofRidgeComponentExecutor`)
- `SupportSurface` now retains the resolved Minecraft `BlockState` and queries `RoofTopologyExtractor.localVoxelShapeTopY(state, blockY, lx, lz)` at exact sub-block coordinates `clamp01(pt - col + 0.5)`.
- A block seated at `baseY = blockY + 1` requires `Double.isFinite(localTopY)` and `|localTopY - (blockY + 1.0)| <= 1e-4` (flush full block, top slab, double slab, or upper half of a stair).
- Bottom slabs (`y + 0.5`) and lower stair steps (`y + 0.5`) are rejected with `half_block_unsupported_top` (`E_ROOF_COMPONENT_UNATTACHABLE` when `strict_attachment=true`; cleanly omitted without mutating roof slabs when `strict_attachment=false`).
- **Evidence**: `RF01_bottom_slab_rejection`, `RF02_lower_vs_upper_stair_step`, plus `assertRealPhysicalContact(...)` across `RC01`–`RC11`.

### Task 2 — Atomic Candidate → Validate → Commit & Unified `strict_attachment`
- All 4 roles (`apex_finial`, `ridge_terminal`, `ridge_crest`, `hip_ridge`) construct complete candidate voxel units and validate every voxel against `PatchOccupancyIndex`, `ProtectedVoidIndex`, `SurfaceBinding.isFullSupport()`, and higher-priority roles **before** committing any voxel.
- Eliminates partial/floating multi-layer fragments when a middle layer is blocked (`RF03`) and clipped 3/4 fragments on even-span 2×2 apexes (`RF04`).
- Converging edges of the same role (e.g. 4 `hip_ridge` edges meeting at an apex/junction) deduplicate cleanly while higher-priority roles (`APEX_FINIAL > RIDGE_TERMINAL > RIDGE_CREST > HIP_RIDGE`) win without duplicate voxels.

### Task 3 & Task 4 — Strict Parameter Contract, Width Parity, Profiles, End Styles & Locked BlockStates
- `RoofRidgeComponentContract` rejects: unknown nested keys, conflicting snake/camel aliases (`roof_ridge_components`/`roofRidgeComponents`, `cap_material`/`capMaterial`, `placement_mode`/`placementMode`, `end_style`/`endStyle`, `strict_attachment`/`strictAttachment`), duplicate roles, non-boolean `strict_attachment`, overflow integers, `placement_mode=array` on point roles (`ridge_terminal`, `apex_finial`), `spacing` with `continuous`, `width > 1` on `hip_ridge`, `end_style` on non-terminal roles, `profile=stepped` with `height < 2`, and `profile=wall_crest` on materials lacking a registered wall variant.
- `RoofRidgeComponentExecutor` enforces exact odd/even `width` parity (odd accepts 1/3 and rejects 2; even accepts 2 and rejects 1/3 -> `E_ROOF_PARAMETER_UNSUPPORTED`), executes real `stepped` layer-by-layer narrowing, real `*_wall` emission for `wall_crest`, `slab[type=bottom]` for `slab_cap`, distinct `flat`/`upturned`/`stepped` terminal geometries, and preserves locked `[...]` BlockStates verbatim (`RF05`–`RF08`).

### Task 5 — Continuous 3D Ridge Connectivity & $O(N)$ Curve Sampler
- `RoofRidgeCurveSampler` replaced repeated arc-length scans with a monotone $O(N)$ segment cursor and clean `ARRAY` endpoint threshold (`totalLen - lastArc >= 0.5 * step`).
- `RoofRidgeComponentExecutor` bridges vertical steps (`|curY - prevY| > 1`) on steep curved / corner-lifted continuous ridges using atomically validated vertical bridge voxels without overwriting roof blocks (`RF09`).

### Task 6 — C.1 Residual Continuity & Support Area Closure
- `RoofTopologyExtractor.localVoxelShapeTopY` returns `Double.NaN` (no whole-box `maxY` fallback) when `(lx, lz)` is uncovered, and `localSupportTopArea` computes actual horizontal top-face area (`1.0` full/slab, `0.5` stairs upper step, `~0.25` wall post) (`RF12`).
- `RoofTopology.SurfaceBinding` adds `expectedSupportCells` and `isFullSupport()`.
- `RoofGenerator` upgrades equal-Y seam `type=top` slabs to `type=double` when `roof_seam_fill=true`, closing the `[Y, Y+0.5]` zero-area air gap against adjacent bottom slabs while preserving physical top `Y+1.0` and authored material ID (`RF11`).
- `RoofSurfaceContinuityAudit.composedColumnConnected` removes the diff-Y (`|yA - yB| == 1`) diagonal edge-only bypass and requires verified equal-Y positive `sharedFaceArea > 1e-4` (`RF11`).
- `RoofSurfaceContinuityAudit.inspectAll` adds expected outer eave coverage validation (`missing_eave_column`) for rectangular `GABLE`/`HIP`/`PYRAMID` roofs with explicit `overhang > 0` (`RF11`).

### Task 7 — Python LLM Capability Integration & Shared Java/Python Parity
- `python_backend/app/models/roof_profile.py`: added `validate_roof_ridge_components(params)` (1-to-1 parity with Java `RoofRidgeComponentContract`) and full nested JSON Schema in `profile_json_properties()`.
- `python_backend/app/services/llm_plan_normalization.py`: preserves `roof_ridge_components` / `roofRidgeComponents` with `AI_PLANNED` provenance.
- `python_backend/app/services/llm_plan_system_prompt.py`: added concise neutral geometry capability docs (zero cultural keyword triggers).
- `src/test/resources/fixtures/roof_profile_parity_fixtures.json`: added 11 shared `ridge_components_*` positive & negative parity fixtures verified by both Python (`test_roof_profile_b1.py`) and Java (`ConstraintParityTest` + `RoofRidgeFidelityC21Test` `RF10`).

### Task 8 — Strengthened `RC01`–`RC12` & New `RF01`–`RF12` Evidence
- Exported under `docs/architecture/samples/phase_02_4_3_c_2_1/`:
  - `verification.json` & `regression-comparison.json` (`66/66` identical to `c_2` and `b_3_1`)
  - `ridge-components-evidence.json` (`RC01`–`RC12` with `execution` traces, topology bindings, and real physical contact assertions)
  - `ridge-fidelity-c21-evidence.json` (`RF01`–`RF12` with normalized params, topology bindings, component voxels, support cells, failure/omit reasons, and SHA-256 geometry fingerprints)
  - `topology-evidence.json` (`RG01`–`RG10`), `capability-matrix.json`, `manifest.json`, and `220` PNG renders.

---

## 3. Design Authority & `DESIGN_DECISION_INVENTORY.md`

- **Authority affected**: `roof_ridge_components` remains strictly **user/AI-owned** (never auto-inserted on cultural keywords; explicit `"none"`/`false`/omission yields bit-for-bit identical bare roofs). Java enforces deterministic geometry & physical contact (`HARD_CONSTRAINT` / `GEOMETRY`).
- **Inventory updated**: Added the `Phase 02.4.3-C.2.1` table to `docs/architecture/DESIGN_DECISION_INVENTORY.md`.

---

## 4. Minecraft In-Game Reproduction Guide

To visually inspect C.2.1 ridge components in Minecraft 1.21.10:
1. Launch Fabric client (`./gradlew runClient`) with a flat world.
2. Submit an `LlmPlan` containing a solid-block `ROOF` (`design_sources.roof_block = "USER_EXPLICIT"`, e.g. `minecraft:stone_bricks` or `minecraft:black_terracotta`) and explicit `roof_ridge_components`, such as:
   - `{"role": "ridge_crest", "material": "minecraft:polished_deepslate", "profile": "stepped", "width": 3, "height": 2}`
   - `{"role": "hip_ridge", "material": "minecraft:deepslate_bricks", "height": 1}` (on curved `power` + `corner_lift` HIP)
   - `{"role": "ridge_terminal", "material": "minecraft:deepslate_brick_stairs", "end_style": "upturned", "height": 2}`
   - `{"role": "apex_finial", "material": "minecraft:gold_block", "height": 2}` (on odd 15×15 or even 16×16 PYRAMID)
3. Verify zero 0.5-block floating gaps along ridges/hips/apexes, clean junction handoff without double-stacked blocks, and full roof shell preservation on preview/confirm/undo.

---

## 5. Honest Disclosure of Unrun Checks

- **Live Minecraft client rendering (`./gradlew runClient`)**: Not executed in this headless CI/workspace environment (all BlockState/VoxelShape checks ran against real Minecraft 1.21.10 registries via `MinecraftRegistryTestBootstrap`).
- **Full non-roof Java test suite (~4,200+ tests)**: Ran the complete 18-class roof test suite + 4 additional historical roof evidence classes + `constraintParityTest` (201 tests) + `userStylePackTest`, not unrelated non-roof unit tests.
- **Live online LLM API generation**: Verified schema, prompt, normalization, and validation offline without external API calls.
