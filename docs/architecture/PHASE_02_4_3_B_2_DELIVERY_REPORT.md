# Phase 02.4.3-B.2 — Corner Lift & Three-Dimensional Eave Geometry

日期：2026-12-05。基准：`20a504b28566e97236111dd1171aaed85a6878fc`。
本阶段先完成 B.1 验收报告中的全部 5 项入口收口（Task 0），再在既有唯一 `LlmPlan → Compiler → GenerationHub → BlockPatch` 生产链中实现二维翼角局部高度场与三维檐线（Tasks 1–8）。
未新增文化模板、建筑类型、关键词路由、独立 ThreadLocal 翼角权威、平行预览路径或修改任何 Golden / Quality Gate 阈值。

## Task 0 — B.1 验收收口

### 0.1 LLM 响应格式与 Strict Schema 策略
- 源码：`python_backend/app/models/llm_plan_json_schema.py`（`resolve_llmplan_json_schema_strict`、`schema_supports_open_component_params`、`iter_llm_plan_response_formats`）。
- 根因：原默认 `LLMPLAN_JSON_SCHEMA=auto` + `LLMPLAN_JSON_SCHEMA_STRICT=true` 会向 OpenAI 兼容 Provider 发送 `components[].params` 为封闭空对象（`additionalProperties: false`）的严格 Schema，导致 Provider 合法返回剥离全部屋顶参数的计划且不触发 fallback。
- 修复：
  - `resolve_llmplan_json_schema_strict()` 默认改为 `false`（loose `json_schema` 保留 `additionalProperties: true` 及开放屋顶参数定义）。
  - 新增 `schema_supports_open_component_params(schema)` 能力检查；在 `auto` 模式下，即使环境变量显式设 `LLMPLAN_JSON_SCHEMA_STRICT=true`，若严格 Schema 封闭 `params` 也会降级使用 loose `json_schema` + `json_object` fallback，不静默剥离建筑设计参数。
  - 通过模拟 Provider 测试（`python_backend/tests/test_roof_profile_b1.py::test_default_response_format_strategy_preserves_open_roof_params`）验证开放参数端到端保留与 400 拒绝后自动回退 `json_object`。

### 0.2 剖面关联参数继承
- 源码：`src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java`（`parameters`、`mergeParameters`）。
- 策略：将 `roof_slope_profile` 与 `roof_profile_exponent` / `roof_profile_knots` 作为关联参数组处理。高权威模式切换时可淘汰已失效的低权威技术默认/派生伴随字段；局部屋顶覆盖宿主非 `USER_EXPLICIT` 剖面模式时退休不兼容的继承伴随字段；**绝不删除** `USER_EXPLICIT` 锁定字段或同组件内 `AI_PLANNED` 冲突（仍发出 `E_ROOF_GEOMETRY_CONFLICT`）。
- 验证：`RoofProfileB1Test::coupledProfileInheritanceRetiresStaleTechnicalCompanionsButPreservesUserLocks`。

### 0.3 Java / Python 共享 Constraint Parity Fixtures
- 共享夹具：`src/test/resources/fixtures/roof_profile_parity_fixtures.json`（17 条正反用例，覆盖大小写空白别名、int/float 等价、`Boolean`（`true` vs `1`）拒绝、同权威别名冲突、低权威非法别名忽略、关联参数低权威淘汰与 `USER_EXPLICIT` 冲突保留、以及 B.2 `corner_lift*` 契约）。
- 修复 `python_backend/app/models/roof_profile.py`：先对全部最高优先级候选执行规范化与严格数值类型校验，再比较等价性，消除原 `True == 1` 与未去空白大小写分歧。
- 双端消费：Java `ConstraintParityTest::roofProfileAndCornerLiftParityFixturesMatchPythonContract`（纳入 `gradlew constraintParityTest` 与 `ci_gate.py`）与 Python `test_roof_profile_b1.py::test_shared_parity_fixtures_match_java_contract`。

### 0.4 能力矩阵细化
- 源码：`RoofGeometryContract.java`（`DESIGN_PARAMETERS` 扩为 14 项，`parameterSupport` 扩为 26 × 14）。
- `roof_slope_profile`：在 `GABLE / DOUBLE_GABLE / XUANSHAN / HIP / XIESHAN / PYRAMID / CROSS_GABLE` 返回 `SUPPORTED`；其余 specialty 屋顶返回 `CONDITIONAL`（仅保留原生曲线 + identity `linear`）。
- `corner_lift / corner_lift_extent / corner_lift_exponent`：在 `HIP / PYRAMID` 返回 `CONDITIONAL`（单层简单矩形域）；其余屋顶返回 `UNSUPPORTED`。
- 最新 26 × 14 能力矩阵已导出至 [capability-matrix.json](samples/phase_02_4_3_b_2/capability-matrix.json)。

### 0.5 B.1 交付证据补齐
- 已生成 [B.1 verification.json](samples/phase_02_4_3_b_1/verification.json) 与 [B.1 regression-comparison.json](samples/phase_02_4_3_b_1/regression-comparison.json)，核验 `phase_02_4_2_5_b` 18/18 与 `phase_02_4_3_b_0` 35/35 完整 `finalVoxels` 100% 一致，并更新 [PHASE_02_4_3_B_1_DELIVERY_REPORT.md](PHASE_02_4_3_B_1_DELIVERY_REPORT.md)。

---

## Tasks 1–6 — 翼角上翘与三维檐线实现

### 数学契约与参数来源（Task 1）
- 源码：`src/main/java/com/formacraft/common/generation/component/util/RoofCornerLift.java`、`DesignParameterRegistry.java`、`python_backend/app/models/roof_profile.py`、`llm_plan_normalization.py`、`llm_plan_system_prompt.py`。
- 复核既有 `ChineseHallRoofGenerator.Shape(overhang, curve, cornerLift)` 与 `RoofGeometryContract.DESIGN_PARAMETERS` 后沿用统一字段名与方块高度单位：
  - `corner_lift`（别名 `cornerLift`）：角部抬升高度，单位方块，有限 JSON 数值，范围 `[0, 16]`（技术预算 `HARD_CONSTRAINT`）；`0` 表示零抬升恒等变换。
  - `corner_lift_extent`（别名 `cornerLiftExtent`）：沿双方向半跨度的影响范围比例，范围 `(0, 0.95]`（严格 `< 1.0` 确保屋脊与攒尖中心顶点永不被抬升；缺省时执行器内部使用 `0.35`，不修改输入计划）。
  - `corner_lift_exponent`（别名 `cornerLiftExponent`）：从外凸角向内部的衰减曲率，范围 `(0, 16]`（缺省 `2.0`）。
  - `corner_lift_extent` / `corner_lift_exponent` 缺失 `corner_lift` 时报 `E_ROOF_GEOMETRY_CONFLICT`。绝不从文化风格关键词自动生成任何翼角参数。
- 连续二维高度场：
  $$Y_{\text{cont}}(x, z) = Y_{\text{eave}} + (H - 1) \cdot f(t(x, z)) + L(x, z)$$
  对每个外凸角 $c = (c_x, c_z)$，令 $r_x = E \cdot \frac{W-1}{2}$、$r_z = E \cdot \frac{D-1}{2}$、$u = \frac{|x-c_x|}{r_x}$、$v = \frac{|z-c_z|}{r_z}$：
  $$L_c(x, z) = \begin{cases} A \cdot (1 - u)^q \cdot (1 - v)^q & u < 1 \land v < 1 \\ 0 & \text{otherwise} \end{cases}$$
  $$L(x, z) = \max_{c \in C_{\text{convex}}} L_c(x, z)$$
  采用 `max` 而非求和作为多角重叠契约，保证峰值有界、$C^0$ 连续且永不重复叠加抬升。基础屋面与局部翼角场相加后统一通过 `RoofProfile.quantize(...)` 量化。

### 真实屋面域角部识别与能力边界（Task 2 / Task 4）
- 源码：`src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceCorners.java`、`RoofGeometryContract.java`。
- 从真实绑定后的 `ComponentFootprintMask` 展开占用栅格扫描全部格点，精确区分外凸角（incident=1）、内凹谷线角（incident=3）与非流形捏合角（diagonal incident=2）。
- B.2 开放单层简单矩形 `HIP` 与 `PYRAMID`（完整保留 B.1 的 `linear` / `power` / `piecewise_linear` 剖面自由组合）。
- L 形（含内凹角）、庭院环形（含内凹角与 `OPEN_TO_SKY`）、六边形攒尖、双檐及 `GABLE` 等不支持域均返回结构化 `CapabilityGap`（`E_ROOF_PARAMETER_UNSUPPORTED`），不擅自更换屋顶类型。

### 执行上下文、三维檐线与包络保护（Task 3 / Task 5 / Task 6）
- 源码：`src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java`。
- `RoofCornerLift` 与 `RoofCornerLift.BoundField` 在 `generateResolved` 解析并绑定一次，以显式不可变参数传入 `generateHipRoof` / `generatePyramidRoof`，**无新增 `ThreadLocal`**，无逐 voxel 参数解析。
- 三维檐线直接由连续屋面边界派生，抬升单元格关闭向下实心填柱（避免飞檐下方产生悬垂实心墙），由既有 `sealSlopeRisers` 保证 6-邻接连续，并按连续高度场最陡上升方向确定楼梯朝向、在角尖/局部极值使用整块 `ROOF_SURFACE`。
- 抬升高度上限 `ceil(corner_lift)` 纳入工作预算校验；最终体素流经既有唯一 `BlockPatch` 生产链（`roof_thickness`、`RoofSurfaceQuery`、`RoofCompositionAudit`、`FinalSpatialValidator`、选区与保护区）。

---

## 设计权威审计（AGENTS.md / Design Authority Audit）

| 变更点 | Owner | 分类 | 验收结论 |
|---|---|---|---|
| `llm_plan_json_schema.py` 开放参数门控 | User/LLM 设计，Python 传输门控 | `FORMAT_REPAIR` / `HARD_CONSTRAINT` | PASS（防止 strict 空 schema 静默剥离设计参数） |
| `RoofGeometryContract` 关联剖面继承与能力矩阵 | User/LLM 设计，Java 权威仲裁 | `FORMAT_REPAIR` / `HARD_CONSTRAINT` | PASS（淘汰低权威默认，绝不删除 `USER_EXPLICIT`） |
| `RoofCornerLift` / `RoofSurfaceCorners` | User/LLM 指定数学参数，Java 校验执行 | `GEOMETRY` / `HARD_CONSTRAINT` | PASS（零文化关键词触发，不支持域返回 `CapabilityGap`） |
| `RoofGenerator` HIP/PYRAMID 消费 | Java 几何执行 | `GEOMETRY` | PASS（零抬升与原屋面逐体素一致，无新 `ThreadLocal`） |
| `DESIGN_DECISION_INVENTORY.md` | 架构治理台账 | Governance | 已追加 B.2 六项记录，未删除既有 WARN/历史条目 |

---

## Task 7 / Task 8 — 生产证据与全量回归结果

所有生产证据已落盘至 `docs/architecture/samples/phase_02_4_3_b_2/`：
- [样本清单 manifest.json](samples/phase_02_4_3_b_2/manifest.json)：54 个生产样本（45 个 B.1 历史冻结 + 9 个新增翼角样本），172 张多视角/剖面/角部渲染图。
- [指纹与测试核验 verification.json](samples/phase_02_4_3_b_2/verification.json)
- [逐体素历史回归比较 regression-comparison.json](samples/phase_02_4_3_b_2/regression-comparison.json)：
  - `phase_02_4_2_5_b`：**18 / 18** `finalVoxels` 100% 一致
  - `phase_02_4_3_b_0`：**35 / 35** `finalVoxels` 100% 一致
  - `phase_02_4_3_b_1`：**45 / 45** `finalVoxels` 100% 一致

新增 B.2 生产样本汇总：

| 样本 | 说明 | 最终体素 | 屋顶体素 | minY | maxY |
|---|---|---|---|---|---|
| `CL01_zero_lift_identity` | `corner_lift=0` 与基础 HIP 逐体素一致 | 1,950 | 1,322 | 4 | 11 |
| `CL02_hip_four_corners` | 矩形 HIP 四角抬升 + 屋脊保持 + 三维檐线采样 | 2,226 | 1,566 | 4 | 11 |
| `CL03_pyramid_apex_preserved` | 矩形 PYRAMID 四角抬升 + 中心顶点/Apex 保持 | 2,116 | 1,510 | 4 | 12 |
| `CL04_extent_wide` | 更大影响范围 `extent=0.65` | 2,154 | 1,422 | 4 | 11 |
| `CL05_exponent_sharp` | 更陡衰减曲率 `exponent=3.5` | 2,158 | 1,426 | 4 | 11 |
| `CL06_power_plus_lift` | B.1 `power` 剖面 + B.2 翼角叠加 | 1,797 | 1,111 | 4 | 12 |
| `CL06_piecewise_plus_lift` | B.1 `piecewise_linear` 分段举折 + B.2 翼角叠加 | 2,108 | 1,402 | 4 | 12 |
| `CL07_even_elongated` | 偶数大长宽比 `28×12` HIP 翼角对称与连通 | 2,324 | 1,592 | 4 | 10 |
| `CL08_envelope_thickness` | `roof_thickness=2` 跟随抬升三维曲面与包络 | 1,734 | 874 | 3 | 11 |

（`CL09` 不支持内凹角/庭院/六边形/双檐/GABLE 诊断与文化关键词零触发由 `RoofCornerLiftB2Test::unsupportedConcaveAndInvalidDomainsReturnStructuredCapabilityGap_CL09` 完整断言验证。）

实际本地验证结果（均于 2026-12-05 执行，未修改 Golden 或降低质量门槛）：
- **Architecture 检查**：4/4 PASS（`check_design_authority_invariants.py`、`check_generation_entrypoints.py`、`check_active_docs.py`、`check_banned_resurrect.py`）。
- **Java 屋顶全量证据与契约批次**（10 个测试类，含 `RoofCornerLiftB2Test` 与 `RoofProfileB1Test`）：100 tests, 0 failures, 0 errors, 0 skipped。
- **Java `constraintParityTest`**：201 tests, 0 failures, 0 errors, 0 skipped（含共享 `roof_profile_parity_fixtures.json`）。
- **Java `userStylePackTest`**：4 tests, 0 failures, 0 errors, 0 skipped。
- **Python `pytest` 全量**：1345 passed, 1 skipped, 0 failed。
- **Quality Gate（`python_backend/eval/ci_gate.py`）**：7/7 PASS（`unittest`、`golden_scenarios` 115/115 HARD、`diversity_ci`、`diversity_negative`、`assembly_repair_negative`、`constraint_parity`、`shape_fixtures`）。

## 未支持能力与验收边界

- 未在 B.2 开放 `XIESHAN`、`XUANSHAN`、L 形/十字/庭院内凹角、六角/八角攒尖、双檐/独立多层屋面的翼角抬升（均明确返回结构化 `E_ROOF_PARAMETER_UNSUPPORTED`）。
- 未在 B.2 实现完整传统屋脊网络（正脊/垂脊/戗脊/山花/宝顶）、独立多层重檐或大规模楼梯/半砖体素化重写（留待 B.3 / C / D 阶段）。
- 本地未执行全量 4,200+ Java 单元测试（已运行全部屋顶/编译/约束一致性/风格包测试与完整 Python/Quality Gate/Architecture 门禁）、未执行 Minecraft 真机渲染或在线 LLM Provider 实测。
- 至此停在 **Phase 02.4.3-B.2**，等待验收后进入 B.3 曲面体素化质量阶段。
