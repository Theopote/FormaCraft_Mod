# Phase 02.4.3-C.4 Delivery Report — Topology-Based Architectural Components & Task 0 Closure

> **Status**: Complete (stopped at C.4; Phase D independent multi-tier roofs / `double_eave` NOT started).
> **Baseline Commit**: `a21740a37224323e72d82b23c7f2ef71709623b5` (Phase C.3.1, CI 4/4 PASS).
> **Scope**: Close all 7 Task 0 composite-geometry boundary items from the C.3.1 review, then deliver generic opt-in topology-bound architectural components (`gable_infill`, `eave_trim`, `edge_sweep`, `component_array`, `library_instance`) integrated with FormaCraft's existing `AssetLibrary` and Python/LLM schema. Zero cultural keyword auto-templates.

---

## 1. Task 0 — Composite Geometry Mandatory Closure (0.1–0.7)

| Subtask | Problem Closed | Implementation & Evidence |
|---|---|---|
| **0.1 Production Result Consumption** | `ComponentPlanCompiler` only wrote back topologies when `!solvedValleys.isEmpty() \|\| !truncatedRidges.isEmpty()` | Separated logging from write-back: whenever `groupSolved.evaluatedCompositePairs() > 0`, all per-roof topologies (including full occlusion, vanished ridges, eave-only trims, convex intersections, and legal empty topology) are re-bound and stored. Verified in `MULTI01_full_occlusion_writeback`. |
| **0.2 Roof Composition Relationship** | All XZ-overlapping roofs were treated as upper-envelope boolean subtraction | Added `CompositeRoofIntersectionSolver.RoofRelation` (`INDEPENDENT`, `COMPOSITE_INTERSECTING`, `HOST_OCCLUDED`, `STACKED_MULTI_TIER`, `COINCIDENT`) and `classifyRelation(...)`. Vertically disjoint roofs (`maxY_a < minY_b - 0.25`) are classified `STACKED_MULTI_TIER` and never truncate lower tiers (preserving Phase D independence). Verified in `MULTI02_stacked_multi_tier_preserved`. |
| **0.3 Marching Squares Correction** | 4-crossing saddle pairing was inverted on `v00=+2,v10=-1,v11=+2,v01=-1,center=+0.5` | Added bilinear Asymptotic Decider `pairSaddleCrossings(...)` (with zero-decider center fallback) pairing `(0,1)` & `(2,3)` when `(decider > 0) == (v00 > 0)` and `(0,3)` & `(1,2)` otherwise. Verified on counterexample, sign flip, rotation, and degenerate cell in `TASK0_03_marching_squares_saddle`. |
| **0.4 Geometric Topology Validation** | Production compiler ran structural-only `validate(topo)` and AABB-only domain bounds | Enhanced `RoofTopologyValidator.validate(net, surfaces)` to check real `surface.contains(x,z)` (catching courtyard openings & L-cutouts) and continuous height residual (`<= 0.45`), and wired plan-space `ResolvedRoofSurface`s into `ComponentPlanCompiler`. Verified in `TASK0_04_geometric_validator`. |
| **0.5 Accurate Intersection Boundary** | `Math.max(ySelf, yOther)` lifted lower truncated endpoints at domain boundaries; fixed 8-step bisection | `bisectCrossingAgainstOthers` averages only equal-height crossings (`|ySelf - yOther| <= 0.15`) and preserves `ySelf` at vertical domain cutoffs; `addCellCrossing` iterates up to 24 steps until `|gMid| <= 1e-4` and records `maxHeightResidual` & `maxEndpointSnapDist` in `SolverTelemetry`. |
| **0.6 Face Provenance & Shared Ownership** | Intersection edges defaulted `adjacentFaceIds` to roof's first face and attached to both roofs | Added `ResolvedRoofSurface.SurfaceQueryResult` & `query(x, z)` returning actual slope `faceId`; assigned deterministic single-owner execution (`sharedEdgeOwners`) on shared intersection edges so two roofs targeting `VALLEY` never double-place. Verified in `AC10_shared_edge_single_owner`. |
| **0.7 Connectivity, Budget & Stable Verification** | Extreme aspect ratios exceeded `MAX_INTERSECTION_GRID_CELLS` after `Math.ceil`; no compile-wide budget; per-edge connectivity not enforced | Added post-ceiling hard cap (`nx * nz <= MAX_INTERSECTION_GRID_CELLS`), compile-wide `MAX_COMPILE_INTERSECTION_SAMPLES = 131,072`, per-edge continuous connectivity enforcement in `RoofRidgeComponentExecutor`, and restored full `verification.json` fingerprint schema (`baselineRevision`, `sourceFingerprint`, `evidenceInputFingerprint`, `rendererFingerprint`, `manifestFingerprint`). Verified in `TASK0_07_aspect_ratio_budget`. |

---

## 2. Tasks 1–6 — Generic Topology-Based Architectural Components

- **Task 1 (`RoofTopologyComponentContract.java`)**: Canonical opt-in `roof_topology_components` contract on `ROOF` (array of specs or `"none"` opt-out; registered in `RoofGeometryContract.DESIGN_PARAMETERS` and exempted from `MaterialFallbackPolicy`). Supports `kind`, `attachment_domain` (`face`/`edge`/`vertex`), `target_ids`, `target_edge_kinds`, `material`, `profile` (`rectangular`/`stepped`/`slab_cap`), `width`, `height`, `spacing`, `endpoint_policy` (`include`/`exclude`/`ends_only`), `vertical_offset`, `outward_offset`, `mirror_x`, `rotation_steps`, `asset_id`, `material_overrides`, `strict_attachment`.
- **Task 2 (`gable_infill` — Region Fill)**: Computes real gable region from `ResolvedRoofSurface` + gable/xieshan boundaries (linear, `Power`, `Piecewise` profiles, odd/even spans, both ridge axes). Delegates default `RoofGenerator.sealRoofWalls` ONLY when `gable_infill` is explicitly authored (0 drift on historical roofs), skipping host walls and `ProtectedVoidIndex` openings (`AC01`, `AC02`, `AC03`).
- **Task 3 (`eave_trim` / `edge_sweep` — Profile Sweep)**: Deduplicated sweep along outer `EAVE`, `INNER_EAVE`, `GABLE_EDGE`, curved/corner-lifted eaves, irregular `L-HIP` eaves, and closed courtyard rings with zero duplicate corner blocks (`AC04`, `AC05`, `AC06`, `AC07`).
- **Task 4 (`component_array` — Arc-Length Array)**: Reuses `RoofRidgeCurveSampler` for true arc-length spacing with `endpoint_policy`, tangent-oriented facing, and atomic per-instance collision/void validation (blocked instances omitted atomically in non-strict mode, failed transparently in strict mode — `AC08`, `AC11`).
- **Task 5 (`AssetLibrary` Integration — `library_instance` & `component_array`)**: Reuses existing `com.formacraft.server.asset.AssetLibrary` (`AssetDefinition`, `src/main/resources/assets/formacraft/asset_library/`, 12 bundled assets including `chinese_dougong_small` and `chinese_eave_detail`) via world-independent `buildAssetCandidates(...)` supporting `BOTTOM_CENTER`/`TOP_CENTER`/`ORIGIN` anchors, `mirror_x`, 90° horizontal rotations, `$material_variable` overrides, and BlockState `facing`/`axis`/`half`/`type` preservation (`AC09`).
  - **Component Library Gap Disclosed**: User-captured `.fccomponent.json` (`ComponentStorage` / `ComponentRecipeLibrary`) requires per-world/player storage paths not present in headless compiler context; C.4 integrates bundled `AssetLibrary` prefabs directly and rejects unknown `asset_id` transparently (`E_ROOF_COMPONENT_UNSUPPORTED`) without building a duplicate library.
- **Task 6 (AI Capability Integration)**: Synced `roof_topology_components` into `python_backend/app/models/roof_profile.py` (validation + JSON schema), `python_backend/app/services/llm_plan_normalization.py` (`AI_PLANNED` preservation), and `python_backend/app/services/llm_plan_system_prompt.py` (neutral geometry capability docs, zero cultural triggers). Verified by `test_roof_topology_components_c4_schema_and_validation` and `AC12`.

---

## 3. Supported & Explicitly Unsupported Domains

- **Supported**:
  - `gable_infill` on `GABLE`, `DOUBLE_GABLE`, `XUANSHAN`, and `XIESHAN` roofs (linear, `Power`, `Piecewise` profiles, odd/even spans, protected openings).
  - `eave_trim`, `edge_sweep`, `component_array`, and `library_instance` on `GABLE`, `HIP`, `PYRAMID`, `XIESHAN`, `CROSS_GABLE`, `L-HIP`, `COURTYARD`, and multi-roof composite topologies.
  - Bundled `AssetLibrary` prefabs (`12` loaded assets) with rotation, `mirror_x`, and `material_overrides`.
- **Explicitly Unsupported (Gated, Never Silently Faked)**:
  - `gable_infill` on gable-less roof types (`HIP`, `PYRAMID`) → `E_ROOF_COMPONENT_UNATTACHABLE` in strict mode, skipped in non-strict mode.
  - Unknown `AssetLibrary` `asset_id` → `E_ROOF_COMPONENT_UNSUPPORTED`.
  - `double_eave` / independent multi-tier roofs (`UNSUPPORTED_DOUBLE_EAVE`, deferred to Phase D).
  - Cultural keyword automatic decorative templates (forbidden by `AGENTS.md`).

---

## 4. Verification Results

| Gate / Check | Result | Detail |
|---|---|---|
| Java Roof & C.4 Test Suites (15 classes incl. all 11 historical sample writers + C.2/C.3/C.3.1/C.4) | **PASS** | `167` tests, `0` failures, `0` errors (`RoofTopologyComponentsC4Test` 16/16 PASS, `CompositeRoofClosureC31Test` 13/13 PASS, `CompositeRoofTopologyC3Test` 15/15 PASS) |
| Python Roof Profile Suite (`pytest python_backend/tests/test_roof_profile_b1.py`) | **PASS** | `32` passed, `0` failed |
| Architecture Gate (all 7 scripts) | **PASS** | `check_architecture.py` (0 debt), `check_dead_code.py` (0 new), `check_unreachable_types.py` (0), `check_design_authority_invariants.py`, `check_generation_entrypoints.py`, `check_active_docs.py`, `check_banned_resurrect.py` |
| Quality Gate (`python_backend/eval/ci_gate.py`) | **PASS (7/7)** | `unittest`, `golden_scenarios` (115/115 HARD), `diversity_ci`, `diversity_negative`, `assembly_repair_negative`, `constraint_parity` (incl. `userStylePackTest`), `shape_fixtures` |
| Frozen Historical Production Evidence (`export_composite_roof_evidence.py --phase c4`) | **PASS (66/66)** | 18/18 (`phase_02_4_2_5_b`), 35/35 (`phase_02_4_3_b_0`), 45/45 (`phase_02_4_3_b_1`), 66/66 (`phase_02_4_3_c_3_1` & `phase_02_4_3_c_3`) byte-identical `finalVoxels` |
| `DESIGN_DECISION_INVENTORY.md` | **UPDATED** | Appended Phase 02.4.3-C.4 table (`GEOMETRY` / `HARD_CONSTRAINT` / `NONBINDING_HINT`) |

### Honest Disclosure of Unrun Checks
- **Live Minecraft 1.21.10 client visual render**: not executed (headless JVM `MinecraftRegistryTestBootstrap` VoxelShape tests ran instead).
- **Full 4,200+ non-roof Java test suite**: not run locally (ran all 15 roof & topology component test suites + `constraintParityTest` + `userStylePackTest`).
- **Live online LLM API calls**: not executed (offline deterministic fixtures and `ci_gate.py` golden scenarios ran instead).
