# Phase 02.4.3-C.0 — Roof Execution Closure Delivery Report

日期：2026-12-06。基准：`ca2a28d3672b7ba265ee31adfb41d78b386419ca`。
本报告记录进入 Phase C.1（屋脊拓扑基础）之前完成的 5 项入口收口任务（Tasks 0.1–0.5），关闭 B.3.1 验收报告中的全部 4 组 P1 与 1 组 P2 问题。未刷新任何历史冻结 Golden，未引入新的文化风格模板或平行生成路径。

---

## 1. 入口缺陷逐项收口与源码证据

### Task 0.1 — 显式方块形态权威与分辨率冲突收口（P1-01）
- **修复**：
  - [RoofSurfaceVoxelizer.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceVoxelizer.java)：
    - 修复 `EXPLICIT_STAIRS` 在屋脊/局部平台/零梯度处错误返回 `surfaceFullBlock()` 的缺陷，改为以确定性对称朝向（`symmetricFallbackFacing`）保持原楼梯类型，使 **100%** 顶层表面方块遵守 `EXPLICIT_STAIRS`。
    - 新增 `validateFormAndResolution(MaterialFamily, Resolution)`：当 `roof_voxel_resolution=half_block` 与 `EXPLICIT_FULL`、`EXPLICIT_STAIRS` 或 `LOCKED_BLOCKSTATE` 冲突时，抛出结构化 `E_ROOF_PARAMETER_UNSUPPORTED`，绝不静默放弃形态或分辨率；`EXPLICIT_SLAB + half_block` 与 `FAMILY_FLEXIBLE + half_block`（含无半砖材质族）保持合法执行。
  - [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java)：在 `generateGableRoof`、`generateHipRoof`、`generatePyramidRoof` 全区域（含翼角影响域内外）统一消费 `FormAuthority`，当非 `FAMILY_FLEXIBLE` 时全屋面走同一 `RoofSurfaceVoxelizer.decide(...)` 契约，消除同屋顶不同区域形态保护不一致问题；缺省 `FAMILY_FLEXIBLE` 无翼角整数屋顶保留原有几何输出。
- **测试证据**：[RoofExecutionClosureC0Test.java](../../src/test/java/com/formacraft/server/compiler/RoofExecutionClosureC0Test.java) `explicitFormAuthorityEnforcedOnAllSurfaceCellsAndConflictsWithHalfBlock_Task01`（以 `allMatch` 核验全部顶层表面方块，区分表面与下方填充方块）。

### Task 0.2 — 半格薄壳物理接缝与真实模型接触分级（P1-02 / P1-03）
- **最小反例复现**：`roof_voxel_resolution=half_block` + `roof_thickness=1` + `roof_seam_fill=false`（左侧整块在 `Y=4`，右侧底部半砖在 `Y=5`；整数列高差 `1 <= thickness`，但真实 `sharedFaceArea == 0`）。
- **修复**：
  - [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java)：在 `hasAuthoredThickness` 校验中检测 `half_block` 下相邻列 `p.dy() - (thickness - 1) > nb.dy()` 导致的零面积物理接缝；未授权 `roof_seam_fill=true` 时返回结构化 `E_ROOF_THICKNESS_UNSUPPORTED`，授权 `roof_seam_fill=true` 时仅在接缝处补最小竖向连接块。
  - [RoofSurfaceContinuityAudit.java](../../src/main/java/com/formacraft/server/compiler/RoofSurfaceContinuityAudit.java)：升级 `VoxelShapeReport`，明确区分 `positiveAreaFaceContacts`（共享面面积 > `1e-4`）、`edgeOnlyContacts`（`touchesEdgeOrPoint` 零面积棱/点接触）、`separatedAdjacentPairs`（完全分离）、`sixNeighborComponents`（6-邻接体素分量）与 `physicalFaceComponents`（正面积模型面接触连通分量）。
- **测试证据**：`RoofExecutionClosureC0Test::physicalHalfBlockThinShellSeamRejectedAndVoxelShapeAuditSeparatesContactTypes_Task02`。

### Task 0.3 — 复合屋面连续性所有权与真实模型桥接（P1-03）
- **修复**：
  - [RoofSurfaceContinuityAudit.java](../../src/main/java/com/formacraft/server/compiler/RoofSurfaceContinuityAudit.java)：`composedColumnConnected(...)` 强制要求非空 `PatchOccupancyIndex`（缺失所有权直接返回 `false`），拒绝 `DECOR_DETAIL`/`ENTRANCE`/`POSTPROCESS`/`FURNITURE`/`CHIMNEY`/`WINDOW` 等无关装饰或非参与方块作为虚假桥接；对同高相邻列使用真实 `BlockPatchTargetResolver` + `OutlineShape` 的 `sharedFaceArea > 1e-4` 校核，拒绝零面积上下半砖伪连通。
  - [ComponentPlanCompiler.java](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java)：保留 `inspectAll(...)` 全量收集机制，向 `composedColumnConnected` 传递 `auditOccupancy`、`roofIdentity` 与 `roofHost`。
- **测试证据**：`RoofExecutionClosureC0Test::composedColumnConnectedRejectsMissingOwnershipDecorAndZeroAreaSlabs_Task03`。

### Task 0.4 — 复合掩码屋面精确预期覆盖域（P1-04）
- **修复**：
  - [ComponentEmitPass.java](../../src/main/java/com/formacraft/server/compiler/ComponentEmitPass.java)：在 `RoofFoundationEmitSupport.bind` 后将每个屋顶的精确裁剪预期域 `expectedPlan` 记录到编译期作用域映射 `expectedRoofColumnsByOwner`（无新 `ThreadLocal`）。
  - [ComponentPlanCompiler.java](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java)：彻底移除基于组件级 `ROOF_COMPOSITE_MASKED` 软告警的宽泛 `compositeMaskedMissing` 放行，改为向 `RoofSurfaceContinuityAudit.inspectAll(...)` 传入 `expectedColumnsPlan`。
  - [RoofSurfaceContinuityAudit.java](../../src/main/java/com/formacraft/server/compiler/RoofSurfaceContinuityAudit.java)：`inExpectedDomain` 取 `ComponentFootprintMask ∩ expectedColumnsPlan`；合法 L 形缺口、合院开口、宿主遮挡在域外直接跳过，而预期域内任何真实缺失列（含不规则屋面内部缺块、完整矩形 `PYRAMID` 中心缺失、真实外檐断层）均严格硬报错。
- **测试证据**：`RoofExecutionClosureC0Test::maskedRoofCoverageDistinguishesLegitimateCutoutFromRealHoles_Task04`（完整覆盖 7 类反例）。

### Task 0.5 — 执行包络半格标高与最终占用闭环（P2-01）
- **修复**：
  - [RoofCompositionAudit.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofCompositionAudit.java)：`ExecutionEnvelope` 明确分离 `baseY`、`baseRoofHeight`、`designedRidgeY`、`designedApexY`、`continuousMaxY`、`preClipBlockMaxY`、`preClipPhysicalTopMaxY`、`finalOccupiedMinY`、`finalOccupiedMaxY`；明确标注诊断 `ThreadLocal` 绝不作为 Phase C 屋脊拓扑的设计权威。
  - [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java) & [ComponentPlanCompiler.java](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java)：由实际 `CellDecision` 位置与 `RoofSurfaceVoxelizer.physicalTopOffset(...)` 计算真实 `preClipBlockMaxY` 与 `preClipPhysicalTopMaxY`，并在终态审计回填 `finalOccupiedMinY`/`finalOccupiedMaxY`。
- **测试证据**：`RoofExecutionClosureC0Test::executionEnvelopeReflectsActualHalfBlockBlockPosAndPhysicalTop_Task05`。

---

## 2. C.0 验收门控结果

- **Architecture Gate**：**4 / 4 PASS**（`check_design_authority_invariants.py`、`check_generation_entrypoints.py`、`check_active_docs.py`、`check_banned_resurrect.py`）。
- **Quality Gate（`python_backend/eval/ci_gate.py`）**：**7 / 7 PASS**（含 115/115 Golden HARD）。
- **Java `constraintParityTest`**：**PASS**（`BUILD SUCCESSFUL`）。
- **Java 屋顶全量测试**：`RoofExecutionClosureC0Test`（5/5）与 `RoofProfileB1Test`（11/11）全部通过；全量 13+ 类屋顶批次及 66 样本历史回归在 C.1 只读拓扑合入后统一执行与导出（见 [PHASE_02_4_3_C_1_DELIVERY_REPORT.md](PHASE_02_4_3_C_1_DELIVERY_REPORT.md)）。
- **未执行范围披露**：未运行 Minecraft 客户端真机渲染与在线 LLM Provider 实测。
