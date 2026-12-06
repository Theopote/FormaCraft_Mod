# Phase 02.4.3-B.3.1 — Roof Voxel Fidelity & Final Continuity Closure

日期：2026-12-06。基准：`5239e09345988d7e2bed5cf0159018df4945ddab`。
本阶段为进入 Phase C 之前的有限收口阶段，仅关闭 B.3 验收报告中指出的 6 项 P1 问题与 1 项 P2 问题，未启动 Phase C（屋脊网络、宝顶/吻兽）、未新增独立重檐屋顶或文化模板、未刷新任何历史冻结 Golden（`phase_02_4_2_5_b`、`phase_02_4_3_b_0`、`phase_02_4_3_b_1`、`phase_02_4_3_b_2`、`phase_02_4_3_b_3`）。

---

## 1. B.3 遗留问题逐项关闭与源码证据

### Task 1 — `half_block` 物理顶面标高契约（P1）
- **原反例**：B.3 中连续上升高度 `R ∈ {0.0, 0.5, 1.0, 1.5, 2.0}` 使用 `slab[type=bottom]` 放置于 `baseY + floor(R)`，导致物理顶面标高为 `5.0, 4.5, 6.0, 5.5, 7.0`（交替锯齿下降，且真实物理顶面误差反大于整数模式）。
- **修复**（[RoofSurfaceVoxelizer.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceVoxelizer.java)）：
  - 统一目标物理顶面标高契约：$S = \text{baseY} + 1.0 + R$，量化步长 $m = \operatorname{round}(2R)$：
    - 偶数 $m = 2k$：放置整块/楼梯于 `BlockPos.y = baseY + k`（真实 `VoxelShape` 上表面 `baseY + k + 1.0`）；
    - 奇数 $m = 2k + 1$：放置 `slab[type=bottom]` 于 `BlockPos.y = baseY + k + 1`（真实 `VoxelShape` 上表面 `baseY + k + 1.5`）。
  - 单调递增 `R ∈ {0.0, 0.5, 1.0, 1.5, 2.0}` 严格产出单调递增物理顶面 `5.0, 5.5, 6.0, 6.5, 7.0`。
  - 新增 `actualVoxelShapeSurfaceMAE(RoofSurfaceField, int baseX, int baseZ, List<BlockPatch>)`，基于真实 Minecraft `BlockState.getOutlineShape(...).getBoundingBox().maxY + patch.dy()` 计算实际顶面 MAE，而非仅依赖理论数学半格数组。
- **测试证据**：[RoofVoxelFidelityB31Test.java](../../src/test/java/com/formacraft/server/compiler/RoofVoxelFidelityB31Test.java) `task1_halfBlockPhysicalTopSurfaceIsMonotonicAndReducesActualVoxelShapeMAE` + [RoofVoxelizationB3Test.java](../../src/test/java/com/formacraft/server/compiler/RoofVoxelizationB3Test.java) `vx06_halfBlockShallowReducesErrorAndUsesBottomSlabs`（实测 `actualVoxelShapeSurfaceMAE < integerMAE`）。

### Task 2 — `half_block` 非矩形/复杂屋面域显式门控（P1）
- **根因**：`RoofGeometryContract` 仅按屋顶类型名允许 `HIP`/`PYRAMID` 使用 `half_block`，未在复杂子域（L 形 `HIP`、合院环形 `HIP`、六边形 `PYRAMID`）入口处拦截，导致未接入 `RoofSurfaceVoxelizer` 的路径静默忽略 `roof_voxel_resolution=half_block`。
- **修复**：
  - [RoofGeometryContract.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java)：`validateParameters` 检查生效的 `roof_voxel_resolution=half_block`；`validateSurfaceParameters` 对 `HIP`/`PYRAMID` 的非矩形/合院/六边形域抛出 `E_ROOF_PARAMETER_UNSUPPORTED`。
  - [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java)：在 `generateLShapedHip`、`generateCourtyardAnnularRoof`、`generateHexagonPyramidRoof` 入口增加 fail-closed `RoofGeometryContract.unsupported(...)` 门控。
- **测试证据**：`RoofVoxelFidelityB31Test::task2_halfBlockRejectedOnUnsupportedNonRectangularDomains`。

### Task 3 — 显式材质与方块形态权威保护（P1）
- **根因**：B.3 中若用户显式指定 `roof_block=minecraft:oak_slab`、`minecraft:oak_stairs`、`USER_EXPLICIT` 的 `minecraft:stone_bricks`、独立 `surfaceFullBlock` 或带 `[...]` 属性锁定的 `BlockState`，体素化器可能静默覆盖其形态；此外 `ExplicitMaterialPolicy` 在递归校验组件参数时会误将 provenance 元数据 `design_sources.roof_block="USER_EXPLICIT"` 识别为非法方块 ID（`E_MATERIAL_INVALID`）。
- **修复**：
  - [RoofSurfaceVoxelizer.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceVoxelizer.java)：引入 `FormAuthority`（`FAMILY_FLEXIBLE`、`EXPLICIT_FULL`、`EXPLICIT_STAIRS`、`EXPLICIT_SLAB`、`LOCKED_BLOCKSTATE`）、`MaterialFamily.detectAuthority(params)` 与 `MaterialFamily.rawAuthoredRoofBlock(params)`，在非 `FAMILY_FLEXIBLE` 时严格保留显式形态/属性。
  - [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java)：在 `generateHalfBlockGableRoof`、`generateHipRoof`、`generatePyramidRoof` 全路径接入 `detectAuthority` 与 `rawAuthoredRoofBlock`。
  - [ExplicitMaterialPolicy.java](../../src/main/java/com/formacraft/common/palette/dynamic/ExplicitMaterialPolicy.java)：扫描材质方块 ID 时跳过 provenance 元数据键（`design_sources`、`_param_sources`、`_server_verified_sources`、`_user_constraint_seal`）。
- **测试证据**：`RoofVoxelFidelityB31Test::task3_explicitBlockFormAuthorityPreservesSlabStairsFullAndLockedState`。

### Task 4 — 真实 `VoxelShape` 面接触与碰撞体审计（P1）
- **根因**：B.3 的 `inspectVoxelShapes` 仅统计 6-邻接体素连通分量，未验证真实 `CollisionShape` 与相邻方块共享面投影面积，会漏报 `slab[type=top]` (`[0.5, 1.0]`) 与邻格 `slab[type=bottom]` (`[0.0, 0.5]`) 这种零面积“仅棱接触”接缝。
- **修复**（[RoofSurfaceContinuityAudit.java](../../src/main/java/com/formacraft/server/compiler/RoofSurfaceContinuityAudit.java)）：升级 `VoxelShapeReport`，通过真实 Minecraft `BlockState.getOutlineShape(...)` 与 `getCollisionShape(...)` 统计：
  - `emptyShapes`（轮廓为空）、`emptyCollisionShapes`（碰撞体为空）；
  - `adjacentPairs`（水平相邻对总数）；
  - `positiveAreaFaceContacts`（共享 2D 面投影重叠面积 > `1e-4`）；
  - `edgeOnlyContacts`（共享面重叠面积为 0 的仅棱接触对，精准捕获 `top slab` 邻接 `bottom slab`）。
- **测试证据**：`RoofVoxelFidelityB31Test::task4_voxelShapeAuditDistinguishesPositiveAreaFaceContactFromEdgeOnlyContact`。

### Task 5 — `roof_seam_fill` 能力矩阵权威与结构化故障（P1）
- **根因**：`roof_seam_fill` 未纳入 `RoofGeometryContract.DESIGN_PARAMETERS` 能力矩阵；薄壳 `maxStep > roof_thickness && !roof_seam_fill` 此前抛出普通异常而非结构化 `ParameterFault` / `CapabilityGap`。
- **修复**：
  - [RoofGeometryContract.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java)：将 `"roof_seam_fill"` 纳入 `DESIGN_PARAMETERS`（能力矩阵更新为 **26 × 16**），配置 `parameterSupport(type, "roof_seam_fill")`（`GABLE`/`HIP` 为 `CONDITIONAL`，其余为 `UNSUPPORTED`），并新增 `thicknessUnsupported(String reason)`。
  - [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java)：薄壳陡坡缺口且未授权 `roof_seam_fill=true` 时抛出结构化 `RoofGeometryContract.thicknessUnsupported(...)`（`E_ROOF_THICKNESS_UNSUPPORTED`）。
- **测试证据**：`RoofVoxelFidelityB31Test::task5_roofSeamFillInCapabilityMatrixAndThinShellThrowsStructuredFault`。

### Task 6 — 组合屋檐连续性审计收口（P1）
- **根因**：旧版 `RoofSurfaceContinuityAudit` 在遇到第一处断点即短路返回，可能因放行某一兄弟接缝邻接断点而掩盖同一屋顶其他区域的真实屋檐断裂，且 `requiresFullColumnCoverage` 漏列 `PYRAMID`。
- **修复**：
  - [RoofSurfaceContinuityAudit.java](../../src/main/java/com/formacraft/server/compiler/RoofSurfaceContinuityAudit.java)：将 `RoofTypeKind.PYRAMID` 纳入 `requiresFullColumnCoverage`；新增 `AuditFinding` 与 `inspectAll(...)` 全量收集核心与屋檐断点（绝不短路）；新增 `composedColumnConnected(finalResult, col, neighbor, baseY)` 在最终组合占用场中验证实际物理连通。
  - [ComponentPlanCompiler.java](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java)：遍历 `inspectAll(...)` 全部断点；仅当接缝邻接断点在最终组合 `result` 中经 `composedColumnConnected` 确认为真实物理桥接时才允许软省略，并继续核验该屋顶剩余所有断点。
- **测试证据**：`RoofVoxelFidelityB31Test::task6_composedEaveAuditInspectsAllFindingsAndDoesNotMaskUnrelatedBreak`。

### Task 7 — 真实生产包络执行事实（P2）
- **根因**：B.3 的 `VX04` 由测试端重新估算 `continuousMaxY` 与 `preClipVoxelMaxY`，而非由生产 `RoofGenerator` 从真实 `RoofSurfaceField` 直接上报。
- **修复**：
  - [RoofCompositionAudit.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofCompositionAudit.java)：新增不可变记录 `ExecutionEnvelope(roofId, baseRoofHeight, continuousMaxY, preClipVoxelMaxY)` 与 `recordExecutionEnvelope(...)` / `lastExecutionEnvelope(...)`（在 `clear()` 中清理）。
  - [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java)：在 `generateHalfBlockGableRoof`、`generateHipRoof`、`generatePyramidRoof` 中直接从实际执行的 `RoofSurfaceField` 上报 `ExecutionEnvelope`。
- **测试证据**：`RoofVoxelFidelityB31Test::task7_productionExecutionEnvelopeIsRecordedFromRoofSurfaceField` 与 `RoofVoxelizationB3Test::vx04_highCornerEnvelopeSeparatesMetrics`（直接读取 `RoofCompositionAudit.lastExecutionEnvelope("roof")`）。

---

## 2. 生产证据导出与历史冻结回归（66 样本 / 220 渲染图）

通过 `py scripts/export_composite_roof_evidence.py --phase b31` 导出全部 66 个生产样本至 [docs/architecture/samples/phase_02_4_3_b_3_1/](samples/phase_02_4_3_b_3_1/)（含 [manifest.json](samples/phase_02_4_3_b_3_1/manifest.json)、[verification.json](samples/phase_02_4_3_b_3_1/verification.json)、[regression-comparison.json](samples/phase_02_4_3_b_3_1/regression-comparison.json)、[capability-matrix.json](samples/phase_02_4_3_b_3_1/capability-matrix.json)）。

### 历史冻结回归结果
- `phase_02_4_2_5_b`：**18 / 18** `finalVoxels` 100% 逐体素一致
- `phase_02_4_3_b_0`：**35 / 35** `finalVoxels` 100% 逐体素一致
- `phase_02_4_3_b_1`：**45 / 45** `finalVoxels` 100% 逐体素一致
- `phase_02_4_3_b_2`：**46 / 54** 完全一致（与 B.3 相同的 8 个翼角修复差异，**0 项新增差异**）
- `phase_02_4_3_b_3`：**63 / 66** 完全一致；仅 3 个显式启用 `roof_voxel_resolution=half_block` 的样本因 Task 1 物理顶面标高契约修复产生预期差异（其余 63 个样本，包括全部 54 个历史样本与 9 个非 `half_block` B.3 样本 100% 逐体素一致）：

| 样本 | B.3 体素 | B.3.1 体素 | added | removed | stateChanged | 授权修复原因 |
|---|---:|---:|---:|---:|---:|---|
| `VX06_half_block_shallow` | 1,872 | 1,995 | +240 | -117 | 214 | Task 1 物理顶面标高契约（奇数半格 `m=2k+1` 底部半砖置于 `baseY+k+1`，顶面 `baseY+k+1.5` 单调递增） |
| `VX07_juzhe_plateau_half_block` | 2,036 | 2,068 | +240 | -208 | 136 | Task 1 物理顶面标高契约 |
| `VX12_full_continuity_pyramid` | 1,657 | 1,788 | +272 | -141 | 272 | Task 1 物理顶面标高契约 |

---

## 3. 已执行验证与明确限制

完整机器可读记录见 [verification.json](samples/phase_02_4_3_b_3_1/verification.json) 与 [capability-matrix.json](samples/phase_02_4_3_b_3_1/capability-matrix.json)（**26 × 16** 能力矩阵）：
- **Architecture 不变量检查**：**4 / 4 PASS**（`check_design_authority_invariants.py`、`check_generation_entrypoints.py`、`check_active_docs.py`、`check_banned_resurrect.py`）。
- **Java 屋顶全量契约与 B.3.1 批次**（12 个测试类，含新增 `RoofVoxelFidelityB31Test`）：**118 tests, 0 failures, 0 errors, 0 skipped**（`BUILD SUCCESSFUL`）。
- **Java `constraintParityTest`**：**201 tests, 0 failures, 0 errors, 0 skipped**。
- **Java `userStylePackTest`**：**4 tests, 0 failures, 0 errors, 0 skipped**。
- **Python 屋顶专项测试（`pytest tests/test_roof_profile_b1.py`）**：**30 passed, 0 failed**。
- **Quality Gate（`python_backend/eval/ci_gate.py`）**：**7 / 7 PASS**（`unittest`、`golden_scenarios` 115/115 HARD、`diversity_ci`、`diversity_negative`、`assembly_repair_negative`、`constraint_parity`、`shape_fixtures`）。

### 未在本地本轮执行的范围（诚实披露）
- 未运行 Minecraft 客户端真机渲染与截图（但已通过 Fabric `MinecraftRegistryTestBootstrap` 在 JVM 中运行真实 `BlockState.getOutlineShape` / `getCollisionShape` 与 2D 共享面重叠面积校验）。
- 未在本地全量运行 4,200+ 非屋顶 Java 单测与全量 1,346 Python `pytest`（本轮仅运行全部 12 个屋顶相关 Java 测试类 + `constraintParityTest` + `userStylePackTest` + `test_roof_profile_b1.py` + `ci_gate.py` 7/7；全量测试待远程 CI 覆盖）。
- 未执行在线 LLM Provider 实测。

---

## 4. 设计权威审计（AGENTS.md）

| 变更点 | Owner | 分类 | 结论 |
|---|---|---|---|
| `RoofSurfaceVoxelizer.decideHalfBlock` 物理顶面契约 | Java 几何体素化 | `GEOMETRY` | PASS（修正奇数半格锯齿下降，不改变用户/AI 选定的分辨率） |
| `RoofGeometryContract` / `RoofGenerator` 非矩形 `half_block` 门控 | Java 能力边界 | `HARD_CONSTRAINT` | PASS（显式返回 `E_ROOF_PARAMETER_UNSUPPORTED`，绝不静默降级） |
| `RoofSurfaceVoxelizer.FormAuthority` + `ExplicitMaterialPolicy` 跳过 provenance | User/LLM 选材质形态，Java 保真 | `HARD_CONSTRAINT` / `FORMAT_REPAIR` | PASS（保护显式 slab/stairs/`USER_EXPLICIT` 整块/锁定 BlockState，不误报 `design_sources`） |
| `RoofSurfaceContinuityAudit` 真实 `VoxelShape`/`CollisionShape` 共享面接触 | Java 终态审计 | `HARD_CONSTRAINT` | PASS（捕获 0 面积仅棱接触，不修改设计意图） |
| `RoofGeometryContract` `roof_seam_fill` 26×16 矩阵 + `E_ROOF_THICKNESS_UNSUPPORTED` | User/LLM 授权接缝，Java 校验 | `HARD_CONSTRAINT` | PASS（结构化 `CapabilityGap`，不静默填实也不静默断开） |
| `RoofSurfaceContinuityAudit.inspectAll` + `ComponentPlanCompiler` 组合接缝校验 | Java 终态审计 | `HARD_CONSTRAINT` | PASS（不短路掩盖其他屋檐断裂，仅物理连通时放行接缝） |
| `RoofCompositionAudit.ExecutionEnvelope` | Java 几何观测 | `GEOMETRY` | PASS（生产路径真实上报包络事实，不干预设计） |
| [DESIGN_DECISION_INVENTORY.md](DESIGN_DECISION_INVENTORY.md) | 架构治理台账 | Governance | 已追加 B.3.1 条目，未删除既有 WARN |

至此停在 **Phase 02.4.3-B.3.1**，等待验收后进入 **Phase 02.4.3-C**。
