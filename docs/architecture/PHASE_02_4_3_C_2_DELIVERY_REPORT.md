# Phase 02.4.3-C.2 — Final Topology Binding & Ridge Component Execution Delivery Report

日期：2026-12-06。基准：`ca0c8f00c257e585ae046987ab578b4a1e62265e`。
本阶段先完成 Task 0 的 6 项生产拓扑绑定与连续性收口（Tasks 0.1–0.6），通过独立验证后再落地有限范围的通用屋脊构件执行体系（Tasks 1–8：`ridge_crest`、`hip_ridge`、`ridge_terminal`、`apex_finial`）。未开发复合屋面求交拓扑（C.3）、未开发独立重檐（D）、未引入任何基于文化风格关键词的自动构件模板，且全部 66 个历史生产样本保持逐体素完全一致。

---

## 1. Task 0 — C.1 生产闭环与连续性收口证据

| 子任务 | 修复内容与源码位置 | 验证证据 |
|---|---|---|
| **0.1 两阶段终态拓扑绑定** | [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java) 仅执行 Stage 1（派生未绑定设计拓扑 `recordUnboundTopology`）；[ComponentPlanCompiler.java](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java) 在宿主裁剪、组合施工、开口保护与占用仲裁之后执行 Stage 2：按 `slot.anchor()` 平移至计划/世界坐标（`translated(dx, dy, dz)`），基于实际保留的 `roofSurfacePatches` 与 `occludedColumns` 绑定至编译期上下文 `boundRoofTopologiesByOwner`（不以诊断 `ThreadLocal` 为唯一执行权威）。 | `RoofTopologyClosureC2Task0Test::productionTwoStageBindingReflectsRealForeignHostClipping_Task01`、`productionBindingTranslatesNonZeroSlotOffsetIntoPlanSpace_Task01` |
| **0.2 统一连续几何契约** | [RoofTopologyExtractor.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofTopologyExtractor.java) 引入共享 `normalizedRunProgress(localCoord, span)`，与 `RoofGenerator` 共同采用 `RoofPitchGeometry.halfRun(span)`，在保持偶数跨度理想连续中心（如 `7.5`）的同时消除两套独立高度公式。 | `unifiedHalfRunContractMatchesProductionEvenSpanGable_Task02` |
| **0.3 真实局部附着区域** | [RoofTopology.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofTopology.java) 的 `SurfaceBinding` 扩展 `supportCells`（完整多格支撑区，如偶数 2×2 中心平台全部 4 格）、`supportArea`、`BOUND_STAIRS` 与 `MAX_VERTICAL_BIND_DELTA = 1.5`；`localVoxelShapeTopY(...)` 精确区分楼梯低半部（`+0.5`）与高半部（`+1.0`）。 | `multiCellSupportRegionAndStairsLocalVoxelShapeTopY_Task03` |
| **0.4 重檐与复杂域显式门控** | `RoofGenerator.recordDerivedTopology` 显式拦截 `doubleEave`（`UNSUPPORTED_DOUBLE_EAVE`）、非矩形域（`UNSUPPORTED_NON_RECTANGULAR`）与非基础屋顶类型（`UNSUPPORTED_ROOF_TYPE`），不再将双檐错误送入单层拓扑或静默吞掉异常。 | `doubleEaveRoofIsExplicitlyGatedOutOfSingleLayerTopology_Task04` |
| **0.5 连续性收口** | [RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java) 复用 `RoofSurfaceContinuityAudit.sharedFaceArea(...)` 拦截同整数高度的 `bottom slab` / `top slab` 零面积薄壳缺口；[RoofSurfaceContinuityAudit.java](../../src/main/java/com/formacraft/server/compiler/RoofSurfaceContinuityAudit.java) 移除 `abs(yA-yB)==1` 无条件放行并验证实际竖向 VoxelShape 接触与 `RoofCompositionAudit.areComposedSiblings(...)` 合法组合成员所有权。 | `equalYSlabThinShellGapAndComposedOwnershipAndAirGapRejected_Task05` |
| **0.6 生产集成验证** | [RoofTopologyClosureC2Task0Test.java](../../src/test/java/com/formacraft/server/compiler/RoofTopologyClosureC2Task0Test.java) 全部测试直接读取生产编译产出的 `RoofCompositionAudit.lastTopology(...)`，不再依赖手工 `extract + bind`。 | 6/6 PASS |

---

## 2. 通用屋脊构件参数契约与曲线采样（Tasks 1, 2）

- **显式可选契约**（[RoofRidgeComponentContract.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofRidgeComponentContract.java)）：
  - 仅在 `ROOF.params.roof_ridge_components` 被用户或 AI 显式声明时启用；缺省或 `"none"`/`false` 时 100% 恒等跳过，绝不因中式/传统等文化风格词自动插入。
  - 支持 4 类通用几何角色：`ridge_crest`、`hip_ridge`、`ridge_terminal`、`apex_finial`，允许用户/AI 自由控制 `material`、`cap_material`、`profile`（`rectangular`/`stepped`/`slab_cap`/`wall_crest`）、`placement_mode`（`continuous`/`array`）、`height`（1–8）、`width`（1–3）、`spacing`、`end_style`（`flat`/`upturned`/`stepped`）与 `strict_attachment`。
- **通用三维曲线采样器**（[RoofRidgeCurveSampler.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofRidgeCurveSampler.java)）：
  - 基于 `RoofEdge.continuousCurve` 计算累积三维弧长，支持 `continuous` 密采样（步长 `0.45` 格 + 坐标去重，避免斜脊镂空或重复堆叠）与 `array` 等弧长阵列间距；通过 `symmetricColumns` 对偶数半格中线自动对称覆盖左右双列。

---

## 3. 四类屋脊构件执行与统一主链保护（Tasks 3–7）

- **统一执行器**（[RoofRidgeComponentExecutor.java](../../src/main/java/com/formacraft/server/compiler/RoofRidgeComponentExecutor.java)）在 [ComponentPlanCompiler.java](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java) 中于屋面连续性、形态与接缝审计全部通过后执行，消费编译期 Stage-2 终态绑定拓扑 `boundRoofTopologiesByOwner`：
  - **节点优先级去重**：`APEX_FINIAL > RIDGE_TERMINAL > RIDGE_CREST > HIP_RIDGE`，杜绝正脊与斜脊交汇处重复堆叠；
  - **正方形退化 HIP 保护**：`degenerateApex == true` 时不强行生成不存在的 `MAIN_RIDGE`（跳过并记录软告警），同时正常支持 `hip_ridge` 与 `apex_finial`；
  - **主脊双端头定向**：仅绑定 `MAIN_RIDGE` 起终点，依据局部切线 `tangent` 定向楼梯/翘饰，遇外部宿主遮挡且 `strict_attachment=true` 时返回结构化 `E_ROOF_COMPONENT_UNATTACHABLE`；
  - **中央宝顶绑定**：严格绑定 `centralApex()` 及其完整 `supportCells`（奇数 1 格居中，偶数 2×2 平台对称四格），绝不将高翼角误认为宝顶，也不擅自移位；
  - **统一保护与独立所有权**：每个体素写入前均校验 `PatchOccupancyIndex`（零覆盖主体屋面或外部宿主）与 `ProtectedVoidIndex`（零侵入受保护空腔/开口），并以独立 `ROOF_RIDGE_COMPONENT` 写入者提交至唯一 `BlockPatch` 主链。

---

## 4. 生产案例 RC01–RC12 与历史冻结回归（Task 8）

- **专项测试套件**：[RoofRidgeComponentsC2Test.java](../../src/test/java/com/formacraft/server/compiler/RoofRidgeComponentsC2Test.java)（12/12 PASS）
- **结构化构件证据**：[ridge-components-evidence.json](samples/phase_02_4_3_c_2/ridge-components-evidence.json)

| 案例 | 验证场景 | 结果 |
|---|---|---|
| `RC01` | 双坡主脊 `ridge_crest`（15×11） | PASS（11 格连续主脊位于 `x=7, y=10`） |
| `RC02` | 长矩形 HIP 主脊 + 4 斜脊交汇去重 | PASS（0 重复体素） |
| `RC03` | `Power(2.4)` 曲线斜脊 + `corner_lift=3.0` | PASS（翼角处斜脊随上翘至 `y=8`） |
| `RC04` | 偶数跨度 16×12 双坡主脊对称性 | PASS（`x=7` 与 `x=8` 各 12 格完全镜像对称） |
| `RC05` | 正方形 15×15 HIP 退化无主脊 + 宝顶 | PASS（0 主脊方块，2 格中央宝顶） |
| `RC06` | 主脊双端头 `ridge_terminal` 切线定向 | PASS（北端 `facing=north`、南端 `facing=south`） |
| `RC07` | 奇数 15×15 与偶数 16×16 攒尖宝顶 | PASS（奇数 1 格×2 层、偶数 2×2×2 层 = 8 格对称） |
| `RC08` | 高翼角（10.0）与低中央顶点（3）分离 | PASS（宝顶严格落于 `(7, 7..8, 7)`，零偏移至高翼角） |
| `RC09` | 外部宿主遮挡（严格报错 vs 非严格跳过） | PASS（`strict=true` 报 `E_ROOF_COMPONENT_UNATTACHABLE`；`false` 仅放未遮挡端） |
| `RC10` | `half_block` 与楼梯局部表面附着 | PASS（11 格 `slab_cap` 清洁附着，零覆盖屋面半砖） |
| `RC11` | `ROOF_RIDGE_COMPONENT` 独立所有权与屋面零干扰 | PASS（仅增量添加 11 格，屋面壳体 100% 不变） |
| `RC12` | 显式禁用 `"none"` / 缺省（含传统关键词）恒等回归 | PASS（逐体素 100% 一致，零文化自动插入） |

### 历史冻结回归（66 样本 / 220 张渲染图）
见 [regression-comparison.json](samples/phase_02_4_3_c_2/regression-comparison.json) 与 [verification.json](samples/phase_02_4_3_c_2/verification.json)：
- `phase_02_4_2_5_b`：**18 / 18** 一致
- `phase_02_4_3_b_0`：**35 / 35** 一致
- `phase_02_4_3_b_1`：**45 / 45** 一致
- `phase_02_4_3_b_3_1` / `phase_02_4_3_c_1`：**66 / 66** 100% 逐体素一致

---

## 5. 全量验证、设计权威审计与明确限制（Task 9）

- **Java 16 类屋顶全量测试**（含 `RoofRidgeComponentsC2Test`、`RoofTopologyClosureC2Task0Test`、`RoofTopologyFoundationC1Test`、`RoofExecutionClosureC0Test` 及全部 12 类历史屋顶测试）：**151 tests, 0 failures, 0 errors, 0 skipped**（`BUILD SUCCESSFUL`）。
- **Java `constraintParityTest`**：**201 tests, 0 failures**；`userStylePackTest`：**4 tests, 0 failures**。
- **Architecture Gate**：**4 / 4 PASS**；**Quality Gate（`ci_gate.py`）**：**7 / 7 PASS**（115/115 Golden HARD）。
- **设计权威审计（AGENTS.md）**：全部新增类与校验均为 `GEOMETRY` / `HARD_CONSTRAINT`，零文化关键词自动路由，零静默重设计；已同步更新 [DESIGN_DECISION_INVENTORY.md](DESIGN_DECISION_INVENTORY.md)。
- **Minecraft 复现指南**：可将 `RC02`（HIP 主脊+斜脊）、`RC03`（曲面翼角斜脊）、`RC06`（主脊双端头）、`RC07`（偶数 2×2 攒尖宝顶）导入客户端，检查楼梯邻接更新、斜脊曲线贴合及宝顶居中对称视觉效果。
- **明确限制（未在本轮本地执行）**：未运行 Minecraft 客户端真机渲染与截图、未本地运行全量 4,200+ 非屋顶 Java 单测与全量 1,346 Python `pytest`（待远程 CI 覆盖）、未运行在线 LLM Provider 实测。

至此停在 **Phase 02.4.3-C.2**，等待验收后再进入 **Phase 02.4.3-C.3**（复合屋面拓扑求交）。
