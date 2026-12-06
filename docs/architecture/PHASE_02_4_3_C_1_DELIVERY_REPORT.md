# Phase 02.4.3-C.1 — Roof Topology Foundation Delivery Report

日期：2026-12-06。基准：`ca2a28d3672b7ba265ee31adfb41d78b386419ca`（紧接 [C.0 入口收口报告](PHASE_02_4_3_C_0_DELIVERY_REPORT.md)）。
本阶段在确认 C.0 全部入口缺陷收口通过后，建立只读、不可变、可追踪的屋面连续拓扑与真实方块支撑面绑定体系（Tasks 1–8）。未生成任何装饰性屋脊方块/吻兽/宝顶（留待 C.2），未引入文化风格关键词路由或平行建筑计划系统，全部 66 个生产屋面样本与 B.3.1 保持逐体素完全一致。

---

## 1. 屋面拓扑契约与通用几何分类（Tasks 1, 2）

- **源码**：[RoofTopology.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofTopology.java)
- **不可变核心结构**：
  - `Point3d(x, y, z)` 与 `Vec3d(x, y, z)`：保留连续三维世界/计划坐标与单位切线方向，不再用两个整数端点的直线近似屋脊或檐线。
  - **通用几何边分类 `EdgeKind`**：`MAIN_RIDGE`、`HIP_RIDGE`、`VALLEY`、`EAVE`、`GABLE_EDGE`、`APEX`、`JUNCTION`（纯几何拓扑分类，零文化模板）。
  - **通用几何顶点分类 `VertexKind`**：`RIDGE_END`、`APEX`、`JUNCTION`、`EAVE_CORNER`、`GABLE_CORNER`。
  - **屋面引用 `RoofFaceRef`**：记录参与邻接的坡面 ID、坡面角色、外法向与单元数。
  - **实际支撑绑定 `SurfaceBinding`**：分离 `BOUND_SOLID`、`BOUND_HALF_BLOCK`、`OCCLUDED_BY_HOST`、`CLIPPED_OUT`、`UNBOUND`，记录 `supportBlockPos`、`actualSupportTopY` 与实际 `supportBlockState`。
  - **拓扑网络 `RoofTopologyNetwork`**：携带 `roofId`、`hostId`、`roofType`、`baseY`、`designedPeakY`、`degenerateApex`、`vertices`、`edges`、`faces`，并提供 `centralApex()`（严格返回连续设计中央顶点，绝不将高翼角误认为宝顶）与 `discreteSamples()`（离散采样接口）。

---

## 2. 基础屋面拓扑提取与连续三维曲线（Tasks 3, 4）

- **源码**：[RoofTopologyExtractor.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofTopologyExtractor.java)
- **数据流职责**：直接从已解析的连续屋面几何（`RoofTypeKind`、`baseX/baseY/baseZ`、`width/depth/height`、`ridgeAlongDepth`、`RoofProfile`、`RoofCornerLift.BoundField`）派生，不读取任何诊断 `ThreadLocal`。
- **支持范围（只读派生事实）**：
  1. **矩形 `GABLE`（含 `DOUBLE_GABLE`/`XUANSHAN`）**：1 条 `MAIN_RIDGE`、2 个 `RIDGE_END`（带外向切线）、2 条 `EAVE`、4 条沿 `RoofProfile` 连续弯曲的 `GABLE_EDGE`、2 个坡面引用；支持奇偶跨度、长宽互换、`ridge_axis`、平移与非线性剖面。
  2. **矩形 `HIP`**：
     - 非正方形（`width != depth`）：1 条正长度 `MAIN_RIDGE`、2 个 `JUNCTION`、4 个 `EAVE_CORNER`、4 条连续三维 `HIP_RIDGE`（同时叠加 `RoofProfile` 与 `RoofCornerLift.liftAt(lx, lz)`）、4 条连续三维 `EAVE`（完整跟踪翼角上翘曲线）。
     - **正方形退化 `HIP`（`width == depth`）**：`degenerateApex = true`，**0 条 `MAIN_RIDGE`**（杜绝零长度重复边），输出 1 个中央 `APEX` 顶点与 4 条收敛至 `APEX` 的 `HIP_RIDGE`。
  3. **矩形 `PYRAMID`**：1 个严格独立的中央连续 `APEX`（`(baseX + (width-1)/2.0, baseY + height - 1, baseZ + (depth-1)/2.0)`，即使 `corner_lift = 10 > roof_height = 3` 也绝不混淆）、4 条连续三维 `HIP_RIDGE` 与 4 条连续三维 `EAVE`。

---

## 3. 真实方块支撑面绑定（Task 5）

- **方法**：`RoofTopologyExtractor.bind(network, finalRoofPatches, occludedColumns)`
- 通过真实 Minecraft `BlockPatchTargetResolver.resolve(patch)` 与 `BlockState.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN).getBoundingBox().maxY` 建立每列真实顶面支撑表：
  - 偶数跨度中心（如 `16×16` 攒尖中心 `(7.5, y, 7.5)`）自动覆盖 `[floor(x)..ceil(x)] × [floor(z)..ceil(z)]` 2×2 中心支撑单元；
  - 底部半砖（`maxY <= 0.501`）精确绑定为 `BOUND_HALF_BLOCK` 且 `actualSupportTopY = pos.y + 0.5`；
  - 全部候选列位于 `occludedColumns` 时标记为 `OCCLUDED_BY_HOST`（`isAttachable() == false`）；
  - 屋面被选区或外部宿主裁剪缺失时标记为 `CLIPPED_OUT`（`supportBlockPos == null`，杜绝未来 C.2 放置浮空构件）。

---

## 4. 复合屋面拓扑研究（Task 6 — 设计调查与 C.3 边界）

本阶段对 `CROSS_GABLE`、`XIESHAN`、L 形 `HIP` 与合院屋顶进行几何拓扑调查（留待 Phase C.3 完整实现，绝不通过简单合并孤立屋顶清单冒充复合屋脊网络）：

1. **`CROSS_GABLE`（十字双坡）**：
   - 两正交双坡面 $H_1(x,z), H_2(x,z)$ 的真实包络为 $H(x,z) = \max(H_1, H_2)$。
   - 当两正脊等高时，4 条 `VALLEY` 线在中心 `JUNCTION` 交汇；当次脊低于主脊时，次脊在主坡面上形成 T 形 `JUNCTION`，并在两侧派生 2 条非 45° 的曲线 `VALLEY`（若剖面为 `Power`/`Piecewise`，交线 $H_1(x,z) = H_2(x,z)$ 为三维非线性曲线，必须沿 `RoofSurfaceIntersection` 数值求交）。
2. **`XIESHAN`（歇山）**：
   - 顶段为双坡 `MAIN_RIDGE`（长度由 `RoofPitchGeometry.xieshanEndRun` 截短），两端形成 2 个山花顶点 `JUNCTION`；每个 `JUNCTION` 下接 2 条垂脊/博风 `GABLE_EDGE` 过渡至下部四坡斜脊 `HIP_RIDGE`（戗脊），形成 4 个二级 `JUNCTION`（垂脊与戗脊折点）及 2 个三角形山花面 `GABLE_FACE`。
3. **L 形 `HIP`**：
   - 内凹角（`RoofSurfaceCorners.concaveCorners()`）派生 1 条斜向 `VALLEY` 连接内凹檐角与主次正脊交汇的 L 形 `JUNCTION`；外凸角派生 5 条 `HIP_RIDGE`（而非简单拼接两个矩形 HIP 的 8 条斜脊，需裁剪被遮挡半段）。
4. **合院环形屋顶（Courtyard Annular）**：
   - 由 `CourtyardRectangularRoofGeometry` 的内外双檐波前等距线构成闭合矩形环状 `MAIN_RIDGE`（4 条正脊 + 4 个角部 `JUNCTION`），外凸角派生 4 条 `HIP_RIDGE`，内凹天井角派生 4 条 `VALLEY`，且外檐与内檐分属独立闭合环。

---

## 5. 拓扑生产证据 RG01–RG10（Task 7）

- **测试套件**：[RoofTopologyFoundationC1Test.java](../../src/test/java/com/formacraft/server/compiler/RoofTopologyFoundationC1Test.java)（10/10 PASS）
- **结构化拓扑证据**：[topology-evidence.json](samples/phase_02_4_3_c_1/topology-evidence.json)

| 证据 ID | 验证场景 | 关键断言 |
|---|---|---|
| `RG01` | 奇偶跨度矩形双坡（15×11 / 16×12，Z/X 双轴） | 1 `MAIN_RIDGE`、2 `RIDGE_END`、4 `GABLE_EDGE`，偶数脊中线 `5.5` 精确绑定 |
| `RG02` | 长矩形 HIP（25×13） | 1 正长度 `MAIN_RIDGE`、2 `JUNCTION`、4 `HIP_RIDGE`、4 `EAVE` 全部可附着 |
| `RG03` | 正方形退化 HIP（15×15） | `degenerateApex=true`、**0 `MAIN_RIDGE`**（无零长度边）、1 `APEX`、4 `HIP_RIDGE` |
| `RG04` | 偶数攒尖（16×16） | 连续中心 `(7.5, 11.0, 7.5)` 精确绑定 2×2 中心平台（`multi_cell_center_support`） |
| `RG05` | `Power(2.4)` 非线性曲面斜脊 | `HIP_RIDGE` 中点严格低于端点直线弦（真连续三维曲线） |
| `RG06` | 翼角三维檐线（`corner_lift=3.0`） | `EAVE` 两端抬升至 `7.0`、中段保持 `4.0` |
| `RG07` | 高翼角（10.0）与中央顶点（3）分离 | `centralApex()` 严格位于 `(7.0, 6.0, 7.0)`，绝不误选 `14.0` 高翼角 |
| `RG08` | 半砖屋面真实附着标高 | `half_block` 曲坡精确产出 `BOUND_HALF_BLOCK` 且 `actualSupportTopY` 尾数为 `.5` |
| `RG09` | 宿主遮挡与裁剪失效锚点 | 遮挡角 `OCCLUDED_BY_HOST`、裁剪角 `CLIPPED_OUT`（`isAttachable=false`, `supportBlockPos=null`） |
| `RG10` | 平移（+100,+12,-50）与 90° 宽高互换 | 所有顶点/曲线精确刚体平移，宽高互换保持精确正脊长度 |

---

## 6. 未来 C.2 构件附着接口设计（Task 8 — 仅设计，暂不实现）

未来 Phase C.2 的屋脊与端部构件全部由用户或 AI 在 `LlmPlan` 中显式选择构件类型、尺度与材质，Java 仅按 `RoofTopologyNetwork` 与 `SurfaceBinding` 执行确定性几何锚定（**零文化关键词自动注入**）：

| 构件角色（C.2 规划） | 拓扑锚定目标 | 方向与支撑约束 |
|---|---|---|
| 主脊装饰构件（`ridge_crest`） | `EdgeKind.MAIN_RIDGE` 离散采样序列 | 仅在 `binding.isAttachable()` 处放置，底面贴合 `actualSupportTopY` |
| 屋脊端头 / 吻兽（`ridge_terminal`） | `VertexKind.RIDGE_END` / `JUNCTION`（主脊端点） | 使用 `vertex.tangent` 确定朝向（面向脊外端或内向咬脊），`CLIPPED_OUT`/`OCCLUDED_BY_HOST` 跳过 |
| 宝顶 / 顶部构件（`apex_finial`） | `network.centralApex()`（严格限于 `VertexKind.APEX`） | 绝不使用最高方块搜索，支撑取 `actualSupportTopY`（偶数 2×2 平台居中对称） |
| 斜脊构件阵列（`hip_ridge_array`） | `EdgeKind.HIP_RIDGE` 连续曲线采样 | 沿 `edge.tangents` 定向，按 `BOUND_SOLID`/`BOUND_HALF_BLOCK` 贴合曲面斜脊与上翘翼角 |
| 山花及边界构件（`gable_infill` / `bargeboard`） | `EdgeKind.GABLE_EDGE` 围合三角域 | 绑定至山墙平面与宿主边界，受 `ProtectedVoidIndex` 与碰撞保护约束 |

---

## 7. 全量验证、历史回归与明确披露

完整机器可读记录见 [verification.json](samples/phase_02_4_3_c_1/verification.json) 与 [regression-comparison.json](samples/phase_02_4_3_c_1/regression-comparison.json)：
- **历史冻结回归（66 样本 / 220 张渲染图）**：
  - `phase_02_4_2_5_b`：**18 / 18** 一致
  - `phase_02_4_3_b_0`：**35 / 35** 一致
  - `phase_02_4_3_b_1`：**45 / 45** 一致
  - `phase_02_4_3_b_3_1`：**66 / 66** 100% 逐体素一致（C.0 收口与 C.1 只读拓扑对全部 66 个生产样本零意外漂移）
- **Java 屋顶全量测试（14 个测试类，含 `RoofExecutionClosureC0Test` 与 `RoofTopologyFoundationC1Test`）**：**133 tests, 0 failures, 0 errors, 0 skipped**（`BUILD SUCCESSFUL`）。
- **Java `constraintParityTest`**：**201 tests, 0 failures, 0 skipped**；`userStylePackTest`：**4 tests, 0 failures, 0 skipped**。
- **Architecture Gate**：**4 / 4 PASS**；**Quality Gate（`ci_gate.py`）**：**7 / 7 PASS**（115/115 Golden HARD）。
- **明确披露（未在本轮本地执行）**：未运行 Minecraft 客户端真机渲染与截图、未本地运行全量 4,200+ 非屋顶 Java 单测与全量 1,346 Python `pytest`（待远程 CI 覆盖）、未运行在线 LLM Provider 实测。

至此停在 **Phase 02.4.3-C.1**，等待验收后进入 **Phase 02.4.3-C.2**（屋脊与端部构件执行）。
