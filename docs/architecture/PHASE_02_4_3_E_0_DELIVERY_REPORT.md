# Phase 02.4.3-E.0 Delivery Report — Architectural Capability Closure & AI Design Readiness

- **Baseline commit**: `74811f48317146c6a1ca0ebd11a20cd21cf55b6c` (Phase 02.4.3-D.2, remote CI 4/4 PASS `#47849257143`)
- **Scope**: Mandatory D.2 closure (Tasks 0.1–0.7), Full Architectural Capability Inventory & AI Capability Catalog (Tasks 1–2), Live Player Component Library Session Binding (Task 3), Canonical Design Authority Audit, Structured `CapabilityGap` Feedback, Preview/Apply Authority & Multi-Turn Readiness (Tasks 4–7), `EA01`–`EA16` Production Acceptance Suite + 4 E.0 Axonometric Building Renders (Task 8), and Full Gate Verification (Task 9).
- **Hard stop**: Stopped at Phase 02.4.3-E.0 (awaiting acceptance). Phase E.1 (large-scale live online LLM evaluation) and Phase E.2 (live Minecraft client/server visual verification) have **not** started; legacy `RoofGenerator.generateDoubleEave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`).

---

## 1. Task 0 — Mandatory D.2 Closure (7/7 P1 Items Closed)

| Item | Closure Implementation | Production Evidence |
|---|---|---|
| **0.1 Real Architectural Domains** | Replaced 4-side AABB extraction in `InterTierArchitecturalDomain` with real multi-elevation top-surface flood-fill & ordered polyline tracing (`OUTER` + `INNER` courtyard loops, L-shape concave corners, stepped CSG decks). Made extraction lazy (zero overhead when `inter_tier_attachments` is absent). | `EA01` (L-shape 6+ runs incl. concave interior fences), `EA02` (courtyard `OUTER` + `INNER` railings + open center), `EA03` (multi-elevation stepped CSG railings at `Y=5` and `Y=9`), `EA16` (`domainEdgesExtracted == 0`). |
| **0.2 Correct Attachment Semantics** | Separated `UNDER_EAVE_ARRAY` → real `UNDER_EAVE` edges from compiled `RoofTopology` (`EdgeKind.EAVE`), `WALL_CORNICE` → `HOST_WALL_BAND`, `TERRACE_RAILING` → `TERRACE_EDGE`, and `JUNCTION_MOLDING` → ordered 3D `ROOF_HOST_JUNCTION` polylines. | `EA04` (`domainKind="UNDER_EAVE"`, follows real `overhang=2` outside host AABB `[0..12]` with full multi-block `chinese_dougong_small` instances), `EA07` (`domainKind="ROOF_HOST_JUNCTION"`). |
| **0.3 Scoped Support Ownership** | Removed **all** `SupportOwnershipScope.UNRESTRICTED` calls from `GeneralArchitecturalAttachmentExecutor`; derived scoped `SupportOwnershipScope` per host/edge restricting support to owning host, its own hosted roof / authorized junction peer, and self-attachments. | `EA06`: railing resting only on abutting unrelated `m_foreign` rejected with `E_ROOF_COMPONENT_UNATTACHABLE`. |
| **0.4 Order-Independent Column & Beam Dependency** | Canonical dependency ordering always resolves `COLONNADE` before `BEAM_RING` regardless of JSON array order; `BEAM_RING` connects only across surviving column tops along real non-rectangular contours. | `EA05`: `[colonnade, beam_ring]` vs `[beam_ring, colonnade]` on L-shape mass produce byte-identical `ConfirmedPlanIdentity.patchHash`, every column top connects to `beam_ring` at `Y+1`, and zero voxels enter the L-cutout. |
| **0.5 Shared Continuous Sweep & Transactional Rollback** | Unified `JUNCTION_MOLDING` and `TERRACE_RAILING` onto `executeContinuousDomainSweep` with contiguous segment tracking, vertical step bridging, atomic `createdKeys` rollback of isolated 1-cell debris, and iterative post-rollback support re-verification. | `EA07` (`segmentCount >= 4`, continuous junction molding), `EA01`–`EA03`. |
| **0.6 Captured Component Coordinate Contract** | Fixed `ComponentLibrarySnapshot.freezeComponentDefinition` to subtract only `anchor.dx/dy/dz` and store `anchor="ORIGIN"` (zero double size/2 offset), preserving negative local coordinates, `anchorFacing`, exact `allowedFacings`, `supportsMirror` from `placement_rules.allow_mirror`, and `socketIds`. Enforced `isFacingAllowed(facing)` and `relativeFacingFor(facing)` in both `RoofTopologyComponentExecutor` and `GeneralArchitecturalAttachmentExecutor`. | `EA08` (3×2×2 asymmetric `anchor=(1,0,0)` places exact coordinates with zero spurious offset), `EA09` (`anchor.facing=SOUTH`, negative `dx=-1`, `allowed_facing=[NORTH, SOUTH]` rotates 180° accurately and rejects `EAST`/`WEST` with `E_ROOF_COMPONENT_UNSUPPORTED`). |
| **0.7 Strict Per-Kind Capability Matrix & Cross-Language Parity** | Enforced identical `ALLOWED_KEYS_BY_KIND` in Java (`InterTierArchitecturalDomain.parse`), Python (`roof_profile.validate_inter_tier_attachments`), JSON Schema (`profile_json_properties()`), `llm_plan_system_prompt.py`, shared `roof_profile_parity_fixtures.json`, and `ConstraintParityTest.java`. Fixed `strict_attachment=true` with 0 target edges to fail with `E_ROOF_COMPONENT_UNATTACHABLE`. | `EA11`, `EA12`, `ConstraintParityTest` (115/115), `pytest test_roof_profile_b1.py` (32/32). |

---

## 2. Capability Inventory, Live Session Binding & Authority Readiness (Tasks 1–7)

- **Full Architectural Capability Inventory & AI Catalog (Tasks 1–2)**: Documented all 14 architectural domains and all 23 registered `ComponentGenerator`s (21 common + 2 server) with exact entry points, parameter bounds, unsupported combinations, AI expressibility, and production evidence in [ARCHITECTURAL_CAPABILITY_INVENTORY.md](ARCHITECTURAL_CAPABILITY_INVENTORY.md).
- **Live Player Component Library Session Binding (Task 3)**: Wired `LlmPlanPreviewBuilder.capturePlayerSessionSnapshot(worldDir, playerId)` and `ComponentPlanCompiler.withLibrarySnapshot(sessionSnapshot, ...)` into `LlmPlanPreviewBuilder.scheduleBuildPreview` (off-thread worker) and all `tryBuildPreview` compile sites, carrying `snapshotFingerprint` in `CompiledBuildArtifact` / `CompiledSessionPreview`. Verified player A vs B isolation, post-capture disk mutation stability, cross-thread safety, and unknown `asset_id` rejection (`EA10`).
- **Design Authority, Structured Feedback, Preview/Apply Authority & Multi-Turn Readiness (Tasks 4–7)**: Verified `EA13` (shared-edge both compatible layers actually place voxels), `EA14` (Preview/Apply single-artifact `snapshotFingerprint` + `ConfirmedPlanIdentity.patchHash` + `PreviewStorage.digestStructure` identity), `EA15` (structured `CapabilityGap` returned without silent fallback), and documented multi-turn partial-edit contract readiness for Phase E.3 in [ARCHITECTURAL_CAPABILITY_INVENTORY.md](ARCHITECTURAL_CAPABILITY_INVENTORY.md).

---

## 3. Production Evidence & Building Renders (Tasks 8–9)

- **New E.0 Production Acceptance Suite (`ArchitecturalCapabilityClosureE0Test`)**: **16/16 PASS** (`EA01`–`EA16`), exported to [architectural-closure-e0-evidence.json](samples/phase_02_4_3_e_0/architectural-closure-e0-evidence.json).
- **Phase E.0 Axonometric Building Renders** (in `docs/architecture/samples/phase_02_4_3_e_0/`):
  - `ea01_lshape_terrace_railing.png` (`472` voxels — L-shape full real terrace boundary incl. concave interior step railing)
  - `ea02_courtyard_dual_railing.png` (`658` voxels — courtyard host with both outer & inner courtyard railings)
  - `ea04_under_eave_real_topology.png` (`926` voxels — real roof `UNDER_EAVE` overhang asset array)
  - `ea05_lshape_colonnade_beam.png` (`540` voxels — L-shape order-independent colonnade + connected beam ring)
- **Historical Frozen Regression (`regression-comparison.json`)**:
  - `phase_02_4_2_5_b`: **18/18 identical**
  - `phase_02_4_3_b_0`: **35/35 identical**
  - `phase_02_4_3_b_1`: **45/45 identical**
  - `phase_02_4_3_d_2`: **66/66 identical** (0 diffs)
- **5 Distinct Exporter Fingerprints (`verification.json`, `schemaVersion: "1.1"`)**:
  - `sourceFingerprint`: `7b38e403da85b1875c32773fcc48ce1f060c88613d17a79aff8727216aed9ccb`
  - `evidenceInputFingerprint`: `088f806ec612b496946237dbe6a9c70b6b6099d62c85c8e18863b8375818b3d0`
  - `rendererFingerprint`: `5a29bd9723487faa98bcefa5a2ef05730756d77f0d8ce7ecb28db1b787b467c2`
  - `manifestFingerprint`: `2b03519de0bafbca2f45010852466f1159eb2e568bac81766b94eee05648c35f`
  - `canonicalFinalGeometryFingerprint`: `dca158f01a423e13ecfacc6d08b5fd067195f5a36ec1c757e252b4cdca11f95d`
  - `workingTreeUncommitted`: `true` (at export time prior to commit)

---

## 4. Executed Verification Gates & Honest Disclosure

| Verification Gate | Result |
|---|---|
| 24 Java roof/component/multi-tier/closure/parity/historical/regression suites (`--rerun-tasks`, incl. `EA01`–`EA16`, `IT01`–`IT16`, `DT01`–`DT16`, `MT01`–`MT12`, `ConstraintParityTest`, `ComplexBuildRetest`, `Live2252RegressionTest`, and all 11 historical sample writers) | **PASS (0 failures, 0 errors)** |
| `./gradlew userStylePackTest` | **PASS** |
| Python `pytest python_backend/tests/test_roof_profile_b1.py` | **32/32 PASS** |
| 11 Architecture Gate scripts (`scripts/check_*.py`) | **11/11 PASS (0 violations)** |
| 7/7 Quality Gate (`py python_backend/eval/ci_gate.py`, incl. `[6/7] constraint_parity`) | **7/7 PASS** |
| `py scripts/export_composite_roof_evidence.py --phase e0` | **PASS (66/66 historical identical + 4 E.0 building renders)** |

**Not executed in this environment** (explicitly recorded in `verification.json`):
1. Live in-game Minecraft client/server visual screenshot session (Phase E.2).
2. Live online LLM API generation evaluation (Phase E.1).
