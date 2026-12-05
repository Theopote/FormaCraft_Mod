# Phase 02.4.3-B.3 — Roof Surface Voxelization & BlockState Quality

日期：2026-12-06。基准：`9dc001dd66b8d6ee7739d4db03099707dc5d7f93`。
本阶段先完成 B.2 验收报告中的全部 5 项几何与配置收口（Task 0），再在既有唯一 `LlmPlan → Compiler → GenerationHub → BlockPatch` 生产链中建立局部邻域体素化、半格表面表达、厚度与接缝契约及真实 Minecraft `BlockState`/`VoxelShape` 审计（Tasks 1–10）。
未新增文化模板、建筑类型、关键词路由、隐式 `ThreadLocal`、平行预览路径或修改任何历史冻结 Golden / Quality Gate 阈值。

---

## 1. B.2 遗留问题复现与修复证据（Task 0）

### 0.1 偶数跨度屋脊保护
- **反例复现**：`32×16` 偶数跨度 `HIP`、`height=7`、`overhang=0`、`linear`、`corner_lift=3`、`corner_lift_extent=0.95`、`corner_lift_exponent=0.25`。原 `RoofCornerLift.bind()` 使用连续半跨度 `(span - 1) / 2.0 = 7.5`，导致 `rz = 7.125 > 7`，使离散屋脊行 `z ∈ {7, 8}` 在 `(7, 7)` 被额外抬升 `0.9292` 并量化升高 1 格。
- **修复**：[RoofCornerLift.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofCornerLift.java) 的 `bind()` 改为绑定至离散屋脊边界 `RoofPitchGeometry.halfRun(width)` 与 `RoofPitchGeometry.halfRun(depth)`（`32×16` 下 `rz = 0.95 × 7 = 6.65 < 7`），无需事后压低屋脊方块即可从连续函数本身保证完整屋脊与偶数攒尖 2×2 中心平台零抬升。
- **生产证据**：`VX01_even_hip_ridge`（整条屋脊 `x ∈ [7..24], z ∈ {7, 8}` 严格保持 `Y = 10`）、`VX02_even_pyramid_plateau`（`16×16` 攒尖中心 4 格 `(7..8, 7..8)` 严格保持 `Y = 11`）。

### 0.2 变形高度包络区分
- **修复**：[RoofSurfaceQuery.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceQuery.java) 新增不可变 `EnvelopeMetrics` 记录与 `Surface.envelopeMetrics(continuousMaxY)`，明确分离 `baseRoofHeight`、`designedRidgeY`、`designedApexY`、`continuousMaxY`、`voxelizedMaxY`、`finalOccupiedMinY`、`finalOccupiedMaxY`，不再混淆基础设计高度与抬升后峰值。
- **生产证据**：`VX04_high_corner_envelope`（`roof_height=3` + `corner_lift=10`，验证 `baseRoofHeight=3`, `designedRidgeY=6`, `continuousMaxY=14.0`, `voxelizedMaxY=14`, `finalOccupiedMaxY=14`）。

### 0.3 真实跨宿主与选区高度保护
- **生产证据**：`VX05_foreign_host_protection` 构造真实相邻较高第二宿主 `neighbor_tower`（`x ∈ [15..23], height=14`）及严格 `BuildConstraints` 高度选区（`maxY=8`），验证抬升悬挑屋面零侵入外部宿主体量且严格受选区高度裁剪。

### 0.4 连续参数与内部填充施工连续性
- **根因**：B.2 按 `lift > 0.0` 直接关闭 `fillUnder`，导致 `corner_lift = 0.0001`（低于量化阈值、外部整数高度零变化）也会骤然删除整列内部填充。
- **修复**：[RoofSurfaceField.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceField.java) 提供 `isEffectivelyLifted(x, z)`（仅当量化高度确实高于基础屋面量化高度时才抑制向下实心填柱）。
- **生产证据**：`VX03_micro_lift_continuity` 验证 `corner_lift = 0.0001` 与 `corner_lift = 0.0` 产出 **100% 逐体素完全一致** 的最终 `BlockPatch`。

### 0.5 LLM 响应格式显式配置边界
- **修复**：[llm_plan_json_schema.py](../../python_backend/app/models/llm_plan_json_schema.py) 在显式 `LLMPLAN_JSON_SCHEMA=on` 且 `LLMPLAN_JSON_SCHEMA_STRICT=true`（封闭 `components[].params`）时直接抛出明确配置错误 `ValueError`；`prefer_json_object` 仅在 `auto` 模式下生效，与显式 `on` 契约一致；日志记录实际发送的 `strict` 布尔值。
- **测试证据**：`test_roof_profile_b1.py::test_explicit_on_strict_true_raises_config_error_and_prefer_json_object_respects_on`。

---

## 2. 局部体素化契约（Tasks 1, 4, 7）

- **单次采样执行事实**（[RoofSurfaceField.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceField.java)）：每次屋顶执行构造一次不可变轻量数组对象，记录 `occupied`、`baseContinuous`、`liftContinuous`、`totalContinuous`、`baseQuantizedRise`、`quantizedRise`、`halfBlockRise`、`continuousMaxY`、`quantizedMaxY` 及整数/半格 MAE；**无新增 `ThreadLocal`**，无逐 voxel 参数解析。
- **局部邻域梯度朝向**（[RoofSurfaceVoxelizer.java](../../src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceVoxelizer.java)）：基于完整变形连续高度场分析 4-邻域梯度：
  - 局部极大值（屋脊、攒尖顶点、上翘翼角尖端）与平坦平台 → 整块 `fullBlock`；
  - 单方向明确上升（含翼角反向坡面及影响域内外边界） → 面向最陡上升方向的 `stairs[facing=...,half=bottom,shape=straight]`；
  - 双正交方向近似等幅上升 → 依据外凸/内凹邻域占用精确生成 `outer_left`/`outer_right`（外转角）或 `inner_left`/`inner_right`（内谷转角），并列采用对称确定性规则，绝不无依据退回默认 `north`。

---

## 3. 实际 BlockState 选择规则与材质族保真（Task 2）

- 每次屋顶执行通过 `RoofSurfaceVoxelizer.MaterialFamily.resolve(...)` 缓存一次 `MaterialBlockFamily` 查询结果（`fullBlock`、`stairsBlock`、`slabBlock`、`explicitFormLocked`）。
- 若用户/AI 指定无楼梯/半砖变体的材质（如 `minecraft:terracotta`），`stairsBlock == null` 且 `slabBlock == null`，生成器保持原始 `minecraft:terracotta` 整块输出，绝不替换为石砖或木楼梯（`VX11_no_stair_slab_family` 实证）。
- 零文化关键词驱动材质替换。

---

## 4. 半格表面表达适用范围（Task 3）

- 新增显式可选参数 `roof_voxel_resolution`（别名 `roofVoxelResolution`，缺省 `"integer"`，可选 `"half_block"`），已贯通 `DesignParameterRegistry`、`RoofGeometryContract`（26 × 15 能力矩阵）、Python `roof_profile.py`、开放 JSON Schema、规范化与共享 Parity 夹具。
- 适用范围：单层 `GABLE`、`DOUBLE_GABLE`、`XUANSHAN`、`HIP`、`PYRAMID`（其余类型或双檐返回 `E_ROOF_PARAMETER_UNSUPPORTED`）。不改变任何缺省历史屋顶的整数标高量化规则。
- 几何语义：$y_{0.5} = \operatorname{round}(2 Y_{\text{cont}}) / 2$；半格分数位 `k + 0.5` 使用 `slab[type=bottom]` 放置于整数 `BlockPos.y = baseY + k`（真实 Minecraft `VoxelShape` 上表面 `maxY = 0.5`）；整数位 `k` 按邻域梯度选择 `fullBlock` 或定向 `stairs`；无半砖材质族平滑退化为原材质整块。
- 连续误差实证（`VX06_half_block_shallow`）：半格量化 MAE 严格低于整数标高 MAE，且真实 `VoxelShape` 校验确认全部 `bottom` 半砖上界为 `0.5`。

---

## 5. 厚度与竖向接缝契约（Task 5）

- 源码：[RoofGenerator.java](../../src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java#L203-L265)。
- 消除“先 `sealSlopeRisers` 再被 `roof_thickness` 清空删除”的顺序冲突：
  - 未指定 `roof_thickness` 时保留原有 `sealSlopeRisers`；
  - 显式指定 `roof_thickness = t` 时先检查相邻占用列最大高差 `maxStep`：
    - `maxStep <= t`：严格输出 `t` 层薄壳，既保持厚度契约又保持连续（`FB04_thickness_1/2/3`、`CL08` 保持一致）；
    - `maxStep > t` 且未显式授权 `roof_seam_fill=true`：返回结构化 `E_ROOF_THICKNESS_UNSUPPORTED`，不静默断开也不静默填成实心；
    - `maxStep > t` 且显式 `roof_seam_fill=true`：仅在 `step > t` 的陡峭跳变列补齐最小竖向接缝单元，平缓屋脊列仍严格维持 `thickness=1`（`VX10_thickness_seam_contract` 实证）。

---

## 6. 增强连续性审计与新旧几何差异（Tasks 6, 8）

- **审计增强**（[RoofSurfaceContinuityAudit.java](../../src/main/java/com/formacraft/server/compiler/RoofSurfaceContinuityAudit.java)）：将 `PYRAMID` 纳入 `isContinuityAudited()`；对坡屋顶同时审计核心 footprint 与实际生成的悬挑外檐列（排除 `DOME`/`ONION_DOME` 悬挑球面）；新增 `inspectVoxelShapes(List<BlockPatch>)` 使用真实 Minecraft `BlockPatchTargetResolver` 与 `BlockState.getOutlineShape(...)` 区分有效 `BlockState`、`fullBlock`/`stairs`/`bottomSlab`/`topSlab` 模型上表面高度、空碰撞与 6-邻接连通分量数。
- **历史冻结回归**（[regression-comparison.json](samples/phase_02_4_3_b_3/regression-comparison.json)）：
  - `phase_02_4_2_5_b`：**18 / 18** `finalVoxels` 100% 一致
  - `phase_02_4_3_b_0`：**35 / 35** `finalVoxels` 100% 一致
  - `phase_02_4_3_b_1`：**45 / 45** `finalVoxels` 100% 一致
  - `phase_02_4_3_b_2`：**46 / 54** 完全一致（含 `CL01_zero_lift_identity`）；其余 8 个抬升翼角样本（`CL02`–`CL08`）存在明确授权的 B.3 缺陷修复差异（**0 个体素被移除**），明细如下：

| 样本 | added | removed | stateChanged | 授权修复原因 |
|---|---:|---:|---:|---|
| `CL02_hip_four_corners` | +8 | 0 | 56 | Task 0.4（恢复影响域内未抬升整格的 `fillUnder`）+ Task 4（邻域梯度楼梯朝向） |
| `CL03_pyramid_apex_preserved` | +4 | 0 | 56 | Task 0.4 + Task 4 |
| `CL04_extent_wide` | +72 | 0 | 104 | Task 0.4 + Task 4 |
| `CL05_exponent_sharp` | +76 | 0 | 72 | Task 0.4 + Task 4 |
| `CL06_piecewise_plus_lift` | 0 | 0 | 60 | Task 4（影响域边界与转角楼梯朝向） |
| `CL06_power_plus_lift` | 0 | 0 | 64 | Task 4 |
| `CL07_even_elongated` | +4 | 0 | 52 | Task 0.1（偶数跨度 `halfRun` 绑定）+ Task 0.4 + Task 4 |
| `CL08_envelope_thickness` | 0 | 0 | 48 | Task 4（邻域梯度楼梯朝向，厚度与总高度不变） |

- **新增 B.3 生产样本**（[manifest.json](samples/phase_02_4_3_b_3/manifest.json)，共 66 个样本、220 张渲染图）：

| 样本 | 验证重点 | 最终体素 | 屋顶体素 | minY | maxY |
|---|---|---:|---:|---:|---:|
| `VX01_even_hip_ridge` | 32×16 偶数 HIP 反例屋脊零抬升 | 2,506 | 1,120 | 4 | 11 |
| `VX02_even_pyramid_plateau` | 16×16 偶数 PYRAMID 2×2 中心平台零抬升 | 1,276 | 480 | 4 | 11 |
| `VX03_micro_lift_continuity` | `lift=0.0001` 与 `lift=0` 逐体素一致 | 1,950 | 1,322 | 4 | 11 |
| `VX04_high_corner_envelope` | `height=3` + `corner_lift=10` 包络分离 | 1,293 | 697 | 4 | 14 |
| `VX05_foreign_host_protection` | 真实相邻外部宿主 + 选区高度裁剪 | 2,078 | 829 | 4 | 9 |
| `VX06_half_block_shallow` | 浅曲坡 `half_block` 半砖 + MAE 降低 | 1,872 | 706 | 4 | 9 |
| `VX07_juzhe_plateau_half_block` | 分段举折零斜率平台 + `half_block` | 2,036 | 818 | 4 | 11 |
| `VX08_corner_reverse_gradient` | 翼角反向梯度与尖端整块闭合 | 1,892 | 1,202 | 4 | 11 |
| `VX09_corner_stairs_shapes` | 外凸 `outer_*` / 内凹 `inner_*` 转角楼梯 | 1,892 | 1,202 | 4 | 11 |
| `VX10_thickness_seam_contract` | 严格薄壳拒诊 + 显式 `roof_seam_fill=true` | 1,223 | 431 | 4 | 13 |
| `VX11_no_stair_slab_family` | `minecraft:terracotta` 无楼梯半砖族保真 | 1,244 | 516 | 4 | 10 |
| `VX12_full_continuity_pyramid` | PYRAMID+悬挑连续性 + `VoxelShape` + 性能 | 1,657 | 747 | 4 | 12 |

---

## 7. 全量测试与性能结果（Tasks 7, 10）

完整核验记录见 [verification.json](samples/phase_02_4_3_b_3/verification.json) 与 [capability-matrix.json](samples/phase_02_4_3_b_3/capability-matrix.json)（26 × 15 矩阵）：
- **Architecture 检查**：4/4 PASS（`check_design_authority_invariants.py`、`check_generation_entrypoints.py`、`check_active_docs.py`、`check_banned_resurrect.py`）。
- **Java 屋顶全量契约与证据批次**（11 个测试类，含 `RoofVoxelizationB3Test`）：**111 tests, 0 failures, 0 errors, 0 skipped**。
- **Java `constraintParityTest`**（含 19 条共享 Java/Python `roof_profile_parity_fixtures.json`）：**201 tests, 0 failures, 0 errors, 0 skipped**。
- **Java `userStylePackTest`**：**4 tests, 0 failures, 0 errors, 0 skipped**。
- **Python `pytest` 全量**：**1346 passed, 1 skipped, 0 failed**。
- **Quality Gate（`python_backend/eval/ci_gate.py`）**：**7/7 PASS**（含 115/115 Golden HARD 断言）。
- **性能基准**（`VX12`）：单次 `RoofSurfaceField` 采样覆盖小（11×11）、大（45×45）、低矮大跨度（65×15）批次，总耗时远低于 2s 门限（实际数毫秒）。

---

## 8. Minecraft 真实模型验收与明确限制（Task 9）

- **已完成的真实模型校验**：通过 Fabric `MinecraftRegistryTestBootstrap` 在 JVM 中执行真实 `BlockPatchTargetResolver.resolve(...)` 与 `BlockState.getOutlineShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN)`，确认全部楼梯、半砖、整块均为已注册合法 `BlockState`，且 `bottom` 半砖上表面 `maxY == 0.5`、楼梯/整块 `maxY == 1.0`、零空碰撞体。
- **游戏内复现观察指南**：可将 `VX06_half_block_shallow`、`VX08_corner_reverse_gradient`、`VX10_thickness_seam_contract`、`VX12_full_continuity_pyramid` 计划导入客户端，分别从上方、侧面、檐下与翼角 45° 角部检查楼梯 `shape` 邻接与半砖平缓过渡。
- **明确限制**：本地未运行 Minecraft 客户端真机渲染截图、未运行全量 4,200+ Java 非屋顶单测（待远程 CI 执行），也未执行在线 LLM Provider 实测。

---

## 9. 设计权威审计（AGENTS.md）

| 变更点 | Owner | 分类 | 结论 |
|---|---|---|---|
| `RoofCornerLift.bind()` 偶数跨度 `halfRun` | Java 几何执行 | `GEOMETRY` | PASS（保证偶数屋脊与 2×2 平台零抬升） |
| `RoofSurfaceQuery.EnvelopeMetrics` | Java 几何观测 | `GEOMETRY` | PASS（不限制高翼角设计，仅分离度量） |
| `llm_plan_json_schema.py` 显式 `on+strict` 门控 | Python 传输配置 | `HARD_CONSTRAINT` / `FORMAT_REPAIR` | PASS（防止静默剥离开放建筑参数） |
| `RoofSurfaceField` / `RoofSurfaceVoxelizer` | User/LLM 选模式与材质，Java 体素化 | `GEOMETRY` | PASS（无文化替换、无新 `ThreadLocal`、默认兼容） |
| `RoofGenerator` 厚度/接缝契约 | User/LLM 指定厚度与 `roof_seam_fill`，Java 校检 | `HARD_CONSTRAINT` / `GEOMETRY` | PASS（不静默填实薄壳、不静默断开） |
| `RoofSurfaceContinuityAudit` + `VoxelShape` | Java 终态审计 | `HARD_CONSTRAINT` | PASS（覆盖 PYRAMID/悬挑与真实 `BlockState`） |
| `DESIGN_DECISION_INVENTORY.md` | 架构治理台账 | Governance | 已追加 B.3 七项记录，未删除既有 WARN |

至此停在 **Phase 02.4.3-B.3**，等待验收后进入 **Phase 02.4.3-C**（屋脊网络与传统构件）。
