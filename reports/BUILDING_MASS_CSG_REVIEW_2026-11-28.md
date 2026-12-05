# BuildingMass CSG 与楼层几何域传递模块审查报告

- **审查日期**：2026-11-28
- **初始审查基线**：`960673954a20274bd47c9e61050ac3af85c231cc`（`refactor(resolved_geometry): 移除 slab_thickness 和 clear_height 字段`）
- **当前复验 HEAD**：`f05b4c9c3`（`fix(floor-layout): 区分 ground_clear 与 soft floor_height 的 clamp 策略`）
- **审查方式**：静态代码审查、干净基线定向测试、最小反例探针、Java/Python 几何契约对照、全量测试结果复核、当前 HEAD 复验
- **交付性质**：只读审查；未修改业务代码，未提交 Git，未创建 PR
- **总体结论**：初始基线发现 **6 个 P1、3 个 P2、1 个 P3**；审查期间并行提交修复了其中 4 项。对当前 HEAD `f05b4c9c` 复验后，仍确认 **3 个 P1、2 个 P2、1 个 P3**，未发现 P0。

---

## 1. 执行摘要

| ID | 等级 | 问题 | 核心后果 | 当前 HEAD 状态 |
|---|---|---|---|---|
| F-01 | P1 | 单个嵌套 `SUBTRACT` / `INTERSECT` 不进入 CSG | 显式布尔几何被当普通实体，静默生成错误建筑 | **已在 `4365db33` 修复并复验** |
| F-02 | P1 | 非法布尔 op 从编译器未捕获逃逸 | 请求得到异常而非结构化 `capability_gap` | **仍存在，当前 HEAD 复验失败** |
| F-03 | P1 | 默认灯光可写入 CSG carve void | 中庭、洞口被后处理重新填块 | **已在 `4365db33` 修复并复验** |
| F-04 | P1 | 楼层布局使用 post-CSG span 作为 envelope | 抬高体量丢失楼板并误报楼层溢出 | **已在 `4365db33` 修复并复验** |
| F-05 | P1 | peer-fold 接受 `TOWER` / `GATE`，但其生成器不执行 CSG | satellite 被跳过，host 仍按普通塔/门楼生成 | **仍存在，TOWER 当前复验失败** |
| F-06 | P1 | `WallThicknessFitRepair` 无视设计来源 | 删除显式墙厚、强制实心，绕过既有 gap | **仍存在，当前 HEAD 复验失败** |
| F-07 | P2 | Python 不推导隐式 `floor_height` | 楼层溢出在契约阶段漏报 | **已在 `4365db33` 修复并复验** |
| F-08 | P2 | Python 总是把父 envelope 加入 multi-mass | 尺寸验收与 Java CSG envelope 不一致 | **仍存在，当前 HEAD 复验确认** |
| F-09 | P2 | Python 忽略 `SUBTRACT` / `INTERSECT` | 布尔交集被当矩形并集，envelope/outline 错误 | **仍存在，当前 HEAD 复验确认** |
| F-10 | P3 | 楼层默认值文档与实现漂移 | canonical 文档仍写 `≥1 / default 3`，实现为最小 band 4 | **仍存在** |

### 等级定义

- **P0**：广泛数据损坏、不可恢复世界写入、默认主链路普遍失效。本范围未发现。
- **P1**：在受支持输入下静默改变设计、生成错误几何、破坏失败原子性，或直接违反设计权威约束。
- **P2**：规划/验收契约与执行层不一致，造成漏报、误报或错误的后续决策。
- **P3**：文档、可维护性或低概率边界问题，不直接改变常见输出。

### 最重要的结论

1. **CSG domain 的下游消费已部分修复，但路由仍有断点。** 当前 HEAD 已拒绝灯光写入 carve void；然而 `TOWER` / `GATE` peer-fold 仍接受 host，却没有生成器消费 domain。
2. **部分 repair 仍倾向于“修到能编译”，而不是“保留计划或透明失败”。** 墙厚修复是最明确的 `DESIGN_OVERRIDE` 反例；非法 op 也仍未转成 capability gap。
3. **Python 与 Java 的 floor layout 已对齐，但 multi-mass 几何仍不一致。** 当前 Python 能报告隐式楼层溢出，却仍把父 envelope 和所有布尔 part 当矩形并集。
4. **现有测试覆盖了算子核心，却较少覆盖模块接缝。** 基线 66 个既有定向测试全部通过，六个跨层反例也全部通过；当前 HEAD 复验进一步区分了已修复与仍存在项。

---

## 2. 审查范围与架构边界

### 2.1 纳入范围

- `params.masses[]` 的 CSG 路由与 `ADD/UNION`、`SUBTRACT/CARVE`、`INTERSECT` 执行。
- `BuildingGeometryContext` 的 compile-scoped domain 缓存。
- `MassCsgPeerFoldRepair` 的 host/satellite 折叠。
- `MassMainGenerator` 的 CSG shell、floor slice 和 envelope 使用。
- `ComponentEmitPass` 到 `PostProcessContext.BuildingVolume` 的域传递。
- `PostProcessWriteScope`、默认灯光和 exterior integrity 的写入边界。
- `WallThicknessFitRepair` 与 `MassDesignValidator` 的权威/失败语义。
- Python `resolved_geometry.py` 与 `building_contract.py` 的 Java parity。
- 相关测试、canonical 文档和静态门禁。

### 2.2 不纳入范围

- 全仓所有建筑类型、屋顶系统、城市路网、社区包下载与账号体系。
- 真实 Minecraft 世界中的实体更新、玩家通行、邻居更新和存档恢复。
- 性能压测、长期内存分析和网络安全审计。

### 2.3 主链路定位

```text
LlmPlan
  -> Python building_contract / resolved_geometry（计划预检，应与 Java parity）
  -> ComponentPlanCompiler
       -> WallThicknessFitRepair
       -> FloorLayoutOverflowRepair
       -> MassCsgPeerFoldRepair
       -> BuildingGeometryContext.putMass
       -> ComponentGeneratorRegistry / MassMainGenerator
  -> ComponentEmitPass
       -> PostProcessContext.BuildingVolume（AABB + CsgResult domain）
  -> PostProcessPipeline
       -> LightingPostProcessor / ExteriorIntegrityGuard
  -> BlockPatch -> preview / confirm / undo
```

本模块的关键契约是：

- 用户或 LLM 决定体量组合、布尔运算、楼层数和显式尺寸。
- Java 负责确定性地执行体素几何、资源预算、碰撞/写入边界和失败报告。
- Python 只能做与 Java 一致的预检；不能把不支持的布尔运算近似成并集后继续宣称计划有效。

---

## 3. 设计权威审计

| 设计决策 | 当前 Owner | Java 侧责任 | 审计分类 | 对应问题 |
|---|---|---|---|---|
| mass parts 的顺序与布尔运算 | 用户 / LLM | 精确执行；非法 op 透明失败 | `GEOMETRY` + `HARD_CONSTRAINT` | F-01、F-02、F-05 |
| `wall_thickness` / `hollow` | 用户 / LLM | 检查几何可执行性，不得静默实心化 | `DESIGN_OVERRIDE`（阻断） | F-06 |
| `floor_count` / `floor_height` / envelope | 用户 / LLM | 保持 host-local 楼层锚点；不静默增高校准 | `GEOMETRY` + `HARD_CONSTRAINT` | F-04、F-07 |
| 隐式楼层 band | 技术默认值 | Java/Python 使用同一公式 | `TECHNICAL_DEFAULT` | F-07、F-10 |
| 后处理装饰位置 | 风格规划 + Java 技术约束 | 不得写入 carve void / protected clearance | `HARD_CONSTRAINT` | F-03 |
| Python envelope / outline | Java 几何的镜像 | 与 Java 路由和算子语义一致 | `HARD_CONSTRAINT` parity | F-08、F-09 |

**本次审查没有新增关键词、enum、preset、typology 或启发式。** 以下问题均为既有逻辑的边界、权威或 parity 缺陷，不应通过新增建筑类别默认值来“修复”。

---

## 4. 详细发现

本节保留初始基线 `96067395` 的完整证据，以说明问题如何被发现；每项同时标注当前 HEAD `f05b4c9c` 的复验状态。标记为“已修复”的条目不再计入当前问题总数，但仍应作为回归测试资产保留。

### F-01（P1）单个嵌套布尔运算不进入 CSG

**当前 HEAD 状态**：**已修复并复验通过。** [MassBooleanComposition.java:254](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L254) 现在允许单个非 UNION 操作进入 CSG；当前探针确认减法洞被真实执行。

**基线证据**

- [MassBooleanComposition.java:254](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L254) 的 `needsCsg` 在 `list.size() < 2` 时直接返回 `false`；显式 `mass_boolean_composition=true` 也要求至少两个 part。
- [ResolvedMassPart.java:20](../src/main/java/com/formacraft/common/generation/component/util/ResolvedMassPart.java#L20) 的普通路径总是先加入父 envelope，[ResolvedMassPart.java:39](../src/main/java/com/formacraft/common/generation/component/util/ResolvedMassPart.java#L39) 又把每个 nested mass 作为普通 part 加入，不读取其布尔 operation。
- [MassBooleanComposition.java:644](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L644) 的 CSG 路径已经支持“无 y=0 UNION base 时自动补父 envelope”，因此单个减法/交集本身具备定义语义的基础。

**触发条件**

```json
{
  "component_type": "MASS_MAIN",
  "dimensions": {"width": 6, "depth": 6, "height": 4},
  "params": {
    "component_id": "single_carve",
    "anchor_mode": "min_corner",
    "solid": true,
    "masses": [{
      "operation": "subtract",
      "offset": {"x": 2, "y": 0, "z": 2},
      "dimensions": {"width": 2, "depth": 2, "height": 4}
    }]
  }
}
```

**实际结果**

- `needsCsg(component) == false`。
- `(3,1,3)` 本应被减法移除，实际仍由 `MassMainGenerator` 输出实体块。
- 没有 `capability_gap`。

**预期结果**

- 单个显式 `SUBTRACT` 应执行 `envelope - child`。
- 单个显式 `INTERSECT` 应执行 `envelope ∩ child`。
- 如果实现选择暂不支持单算子，应返回结构化 gap，不能静默按 UNION 处理。

**影响**

显式几何操作被忽略，计划 provenance 仍显示为有效规划，用户得到的是“成功但错误”的建筑。这直接违反 plan integrity 和 no silent redesign。

**测试缺口**

- [MassBooleanCompositionTest.java:21](../src/test/java/com/formacraft/common/generation/component/util/MassBooleanCompositionTest.java#L21) 等现有嵌套测试均使用多个 parts。
- 没有“单个 nested op 从 `ComponentPlanCompiler` 到最终 patch”的回归测试。

**修复建议**

1. 将 CSG 路由改为“显式 flag + 非空 masses，或任一显式 op”即可进入，而不是按 part 数量决定。
2. 保持 ordinary stepped tiers 与显式布尔 parts 的边界：裸 dimensions tiers 不应被迫进入 CSG。
3. 增加单 `SUBTRACT`、单 `INTERSECT`、flag + 单 part、空 masses、非法 op 的路由表测试。

---

### F-02（P1）非法布尔 op 未捕获逃逸

**当前 HEAD 状态**：**仍存在。** [MassBooleanComposition.java:267](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L267) 仍在 `needsCsg` 内 strict parse，[MassBooleanComposition.java:718](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L718) 抛出 `E_MASS_CSG_OP_UNSUPPORTED`，[BuildingGeometryContext.java:103](../src/main/java/com/formacraft/common/generation/component/util/BuildingGeometryContext.java#L103) 在 `try` 外调用它；当前期望行为探针因未捕获异常失败。

**基线证据**

- [MassBooleanComposition.java:710](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L710) 的 `parseOpStrict` 会抛出 `IllegalArgumentException("E_MASS_CSG_OP_UNSUPPORTED: ...")`。
- [BuildingGeometryContext.java:103](../src/main/java/com/formacraft/common/generation/component/util/BuildingGeometryContext.java#L103) 在 `try` **之外**调用 `needsCsg(mass)`，而 `needsCsg` 内部会执行 strict parse。
- [ComponentPlanCompiler.java:273](../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java#L273) 直接调用 `BuildingGeometryContext.putMass`，该阶段没有把预期几何错误转换为 `CapabilityGap`。

**触发条件**

两个 nested masses，其中第二个为 `operation: "xor"`，其余设计约束显式省略，避免其他 validator 先返回不完整设计错误。

**实际结果**

```text
java.lang.IllegalArgumentException:
E_MASS_CSG_OP_UNSUPPORTED: xor (expected add|union, subtract|carve, intersect)
```

异常从 `ComponentPlanCompiler.compile` 逃逸，`AssemblyCompileDiagnostics.hasGap() == false`。

**预期结果**

- 返回 `E_MASS_CSG_OP_UNSUPPORTED` 的结构化 `CapabilityGap`。
- 编译器返回空 patch 或明确的失败 outcome，不把内部异常暴露给请求层。
- 保持失败原子性：不生成部分建筑。

**影响**

默认 `/build` 主链路会把可预期的计划错误变成未处理异常，难以区分用户输入问题、模型输出问题和系统故障，也无法走统一的能力缺口/重规划流程。

**测试缺口**

- [MassHarden0221Test.java:73](../src/test/java/com/formacraft/server/compiler/MassHarden0221Test.java#L73) 只验证低层 parser “会抛异常”，没有验证 compiler 的 gap 边界。
- 缺少非法 op 在 nested、peer-fold、缓存预热三条入口的一致性测试。

**修复建议**

1. 在 compiler 入口做一次显式几何校验，将所有预期 `E_MASS_CSG_*` 转成 `CapabilityGap`。
2. 不要让 `needsCsg` 这种布尔谓词承担 strict parse 抛错；拆为无副作用的路由判断和独立验证。
3. 如果保留 `putMass` 内 compose，应将 `needsCsg` 也纳入预期异常捕获范围。
4. 测试断言必须同时检查：无异常逃逸、gap code 正确、patch 为空、无部分写入。

---

### F-03（P1）默认灯光可回填 CSG carve void

**当前 HEAD 状态**：**已修复并复验通过。** [PostProcessWriteScope.java:142](../src/main/java/com/formacraft/common/compiler/postprocess/PostProcessWriteScope.java#L142) 现在优先拒绝 protected void，并把 exterior pad 收窄为面相邻实体格；当前灯光探针不再输出洞内灯笼。

**基线证据**

- [PostProcessContext.java:83](../src/main/java/com/formacraft/common/compiler/postprocess/PostProcessContext.java#L83) 已提供 domain-first occupancy。
- [PostProcessContext.java:91](../src/main/java/com/formacraft/common/compiler/postprocess/PostProcessContext.java#L91) 已提供 `isProtectedVoid`，会检查 authored protected voids 与 `domain.carveVoids()`；基线生产代码中该方法没有调用者。
- [PostProcessWriteScope.java:142](../src/main/java/com/formacraft/common/compiler/postprocess/PostProcessWriteScope.java#L142) 的 `allowsPlace` 只拒绝 clearance，随后允许 `inVolume || inExteriorPad`。
- [PostProcessWriteScope.java:168](../src/main/java/com/formacraft/common/compiler/postprocess/PostProcessWriteScope.java#L168) 的 `inExteriorPad` 实际允许整个扩展 AABB，包括 AABB 内部但不在 domain 的洞。
- [LightingPostProcessor.java:157](../src/main/java/com/formacraft/common/compiler/postprocess/LightingPostProcessor.java#L157) 最终仅用 `scope.allowsPlace` 过滤灯具。
- [PostProcessPipeline.java:50](../src/main/java/com/formacraft/common/compiler/postprocess/PostProcessPipeline.java#L50) 默认加入灯光处理器。
- [ExteriorIntegrityGuard.java:17](../src/main/java/com/formacraft/common/compiler/postprocess/ExteriorIntegrityGuard.java#L17) 只恢复“原本存在但被删除”的 exterior block，不会删除后处理新增到 carve void 的块。

**最小复现**

- domain：`UNION 8×8×8 @ (0,0,0)`，再 `SUBTRACT 2×2×3 @ (2,4,2)`。
- 目标格：`(2,6,2)`。
- 风格：`warm_lantern`，使用默认灯光处理器。

**实际结果**

```text
volume.domainContains(2,6,2)     = false
volume.isProtectedVoid(2,6,2)    = true
scope.allowsPlace(2,6,2)         = true
lighting output contains lantern at (2,6,2)
```

**预期结果**

carve void 是受保护的负空间，默认装饰不得在其中 PLACE 或 CARVE；粗粒度 AABB 不能覆盖精确 domain 的否定结果。

**影响**

CSG 减法在生成阶段被正确执行，却在默认后处理阶段被重新填充。中庭、塔楼核心、门洞等显式负空间可能被灯具、链条或其他装饰破坏。

**测试缺口**

- 现有测试验证 domain 传入 `BuildingVolume`，但没有验证默认 pipeline 之后 carve void 仍为空。
- 没有覆盖“AABB 内部非 domain 格”与“真正 AABB 外部相邻格”的写范围区分。

**修复建议**

1. 在 `allowsPlace` / `allowsCarve` 中优先拒绝 `isProtectedVoid`；不要让其被 AABB pad 隐式授权。
2. 将 exterior pad 收窄为“AABB 外且与 volume 面相邻”的格，而不是扩张 AABB 的全部内部体积。
3. 对 carve voids 建立索引集合，避免每次写判断线性扫描大体量 carve 列表。
4. 增加完整默认 pipeline 回归：输入 patch、domain、carve void，断言最终输出在保护格上无 PLACE/REMOVE。
5. 若未来存在显式授权写入通道，应使用独立参数和测试，不能复用普通装饰 seed 授权。

---

### F-04（P1）post-CSG span 被误当作 authored envelope，导致楼层丢失

**当前 HEAD 状态**：**已修复并复验通过。** [MassMainGenerator.java:503](../src/main/java/com/formacraft/common/generation/component/impl/MassMainGenerator.java#L503) 现在使用 authored envelope 校验楼层，并在 domain 的 minY/maxY 内放置 slice；当前抬高体量探针在 `y=4` 输出楼板且不再误报 overflow。

**基线证据**

- [MassMainGenerator.java:460](../src/main/java/com/formacraft/common/generation/component/impl/MassMainGenerator.java#L460) 使用 `result.envelopeHeight()` 作为 `ResolvedFloorLayout` 的 envelope 高度。
- [ResolvedFloorLayout.java:52](../src/main/java/com/formacraft/common/generation/component/util/ResolvedFloorLayout.java#L52) 从该高度推导 band、`floorYs` 和 `fits`。
- [MassMainGenerator.java:511](../src/main/java/com/formacraft/common/generation/component/impl/MassMainGenerator.java#L511) 用 `y >= envelopeH` 拒绝楼层 slice，但 `floorYs` 是 host-local 坐标。
- [ComponentEmitPass.java:1338](../src/main/java/com/formacraft/server/compiler/ComponentEmitPass.java#L1338) 表明 `CsgResult.bounds()` 是真实体素包围盒，不等同于 authored envelope。

**最小复现**

- authored envelope：`10×10×8`。
- masses：
  1. `ADD 10×10×4 @ y=0`
  2. `SUBTRACT 10×10×4 @ y=0`
  3. `ADD 6×6×4 @ y=4`
- `floor_count=2`、`floor_height=4`、`hollow=true`、`floor_block=oak_planks`。

**实际结果**

```text
domain.minY()          = 4
domain.envelopeHeight() = 4
CompileCapabilityDiagnostics = E_FLOOR_LAYOUT_OVERFLOW
oak floor patches       = 0
```

**预期结果**

- 楼层锚点仍以 authored host-local `y=0` 为基准，`floorYs=[0,4]`。
- `y=0` 因 domain 为空而不放楼板；`y=4` 应在上部体量中放楼板。
- authored height 8 足以容纳 `2×4`，不应误报 overflow。

**影响**

只要 CSG 完全移除底部、保留上部体量，或 domain 的 minY 非零，楼层系统就可能整体丢失楼板并产生错误的 gap。“上部还有建筑”与“楼层布局合理”被错误绑定。

**测试缺口**

- [FloorGeometry0232Test.java:265](../src/test/java/com/formacraft/server/compiler/FloorGeometry0232Test.java#L265) 覆盖 CSG atrium 的洞内不放楼板，但没有覆盖 domain 最小 Y 大于 0 的情况。
- 没有验证“authored envelope”和“post-CSG voxel span”在楼层计算中的分离。

**修复建议**

1. 将 authored/normalized envelope 与 `CsgResult.bounds()` 分开保存。
2. 显式 `floor_count` / `floor_height` 的布局始终使用 authored host-local 高度和锚点。
3. 对 domain 为空的楼层跳过 slab，但不要改变后续楼层的 Y。
4. 仅在没有 authored floor 信息且 `y=0` 无 domain 时，才考虑以 domain minY 作为技术默认，并记录 provenance。
5. 增加非零正 minY、负 minY、底部全 carved、楼层落在空洞中的测试。

---

### F-05（P1）peer-fold 的 host 能力声明与生成器路由不一致

**当前 HEAD 状态**：**仍存在。** [MassCsgPeerFoldRepair.java:238](../src/main/java/com/formacraft/server/compiler/MassCsgPeerFoldRepair.java#L238) 仍接受 `TOWER` / `GATE`，生成器路由未变；当前 TOWER 探针仍显示 host 不消费 folded SUBTRACT。

**当前 HEAD 证据**

- [MassCsgPeerFoldRepair.java:235](../src/main/java/com/formacraft/server/compiler/MassCsgPeerFoldRepair.java#L235) 的 `isMassHost` 接受 `MASS*`、`MAIN_MASS`、`TOWER`、`GATE`。
- [MassCsgPeerFoldRepair.java:199](../src/main/java/com/formacraft/server/compiler/MassCsgPeerFoldRepair.java#L199) 将 satellite 标记为 `mass_csg_folded=true`，之后不再自行发射。
- [ComponentGeneratorRegistry.java:21](../src/main/java/com/formacraft/common/generation/component/ComponentGeneratorRegistry.java#L21) 把 `TOWER` 路由到 `TowerComponentGenerator`，[ComponentGeneratorRegistry.java:25](../src/main/java/com/formacraft/common/generation/component/ComponentGeneratorRegistry.java#L25) 把 `GATE` 路由到 `GateGenerator`，只有 `MASS_MAIN` 路由到 `MassMainGenerator`。
- `TowerComponentGenerator` 与 `GateGenerator` 均不读取 `params.masses[]`，也不调用 `MassBooleanComposition`。

**最小复现**

- host：`TOWER 8×8×8`，`anchor_mode=min_corner`。
- satellite：`MASS_MAIN 2×2×8 @ (2,0,2)`，`host_id=tower_host`，`mass_operation=subtract`。
- TOWER 实际塔心为 `(3,y,3)`。

**实际结果**

- fold 成功且无 gap。
- folded host `needsCsg == true`。
- folded satellite 自身输出空 patch。
- TOWER 仍在 `(3,1,3)` 输出实体，即 folded SUBTRACT 未执行。

**预期结果**

- 要么 host 生成器消费 CSG domain 并切除塔心；
- 要么在 fold 前返回 `E_MASS_CSG_HOST_INVALID` / 不支持 host 的 gap。
- 不能同时接受 host、跳过 satellite，又不执行布尔运算。

**影响**

这是完整的静默失败：计划中的减法既没有执行，也没有 capability gap，最终仍生成普通塔。`GATE` 与 `TOWER` 走同一能力白名单，静态路径具有相同缺陷；本报告仅对 TOWER 做了动态探针。

**测试缺口**

- [MassHarden0221Test.java:99](../src/test/java/com/formacraft/server/compiler/MassHarden0221Test.java#L99) 的 peer-fold 测试使用 MASS host。
- 没有 TOWER/GATE host 的正负能力矩阵，也没有验证 folded satellite 的几何确实由 host 消费。

**修复建议**

1. 在 TOWER/GATE 支持 CSG 之前，将 fold host 限制为真正具备 CSG domain 消费能力的生成器，并返回明确 gap。
2. 若选择支持 TOWER/GATE，应共享“生成普通形状 → 按 CSG domain clip”的管线，而不是只在 repair 层写入 `masses`。
3. `mass_csg_folded` 的跳过条件应由能力契约驱动，不能只信任 repair 已写入标记。
4. 增加 TOWER/GATE × ADD/SUBTRACT/INTERSECT × 成功/拒绝的测试。

---

### F-06（P1）显式墙厚被 repair 静默删除并强制实心

**当前 HEAD 状态**：**仍存在。** [WallThicknessFitRepair.java:46](../src/main/java/com/formacraft/server/compiler/WallThicknessFitRepair.java#L46) 和 [WallThicknessFitRepair.java:49](../src/main/java/com/formacraft/server/compiler/WallThicknessFitRepair.java#L49) 仍删除显式墙厚并强制实心；当前期望行为探针失败。

**当前 HEAD 证据**

- [WallThicknessFitRepair.java:20](../src/main/java/com/formacraft/server/compiler/WallThicknessFitRepair.java#L20) 的 `apply` 能访问 `LlmPlan`，但 `repair(Component)` 没有接收或检查 `designSources`。
- [WallThicknessFitRepair.java:46](../src/main/java/com/formacraft/server/compiler/WallThicknessFitRepair.java#L46) 删除 `wall_thickness`，[WallThicknessFitRepair.java:49](../src/main/java/com/formacraft/server/compiler/WallThicknessFitRepair.java#L49) 强制 `hollow=false`、`void_ratio=0`。
- [ComponentPlanCompiler.java:141](../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java#L141) 和 [ComponentPlanCompiler.java:188](../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java#L188) 在主链路两次调用该 repair。
- [MassDesignValidator.java:202](../src/main/java/com/formacraft/server/compiler/MassDesignValidator.java#L202) 本应返回 `E_WALL_THICKNESS_UNFIT`，但 repair 先把 mass 改成 solid，validator 随后跳过 hollow 检查。
- [CANONICAL_BUILDING_PLAN.md:109](../docs/architecture/CANONICAL_BUILDING_PLAN.md#L109) 明确要求显式墙厚不满足 `2*thickness < min(width,depth)` 时返回该 gap。

**最小复现**

- `MASS_MAIN 2×2×8`
- `hollow=true`
- `wall_thickness=1`
- `void_ratio=0.15`
- `design_sources.wall_thickness=USER_EXPLICIT`
- `design_sources.hollow=USER_EXPLICIT`

**实际 before/after**

| 字段 | repair 前 | repair 后 |
|---|---|---|
| `wall_thickness` | `1` | 键被删除 |
| `hollow` | `true` | `false` |
| `void_ratio` | `0.15` | `0` |
| provenance | `USER_EXPLICIT` | 仍为 `USER_EXPLICIT` |
| capability gap | 无 | 无 |

**预期结果**

保留显式参数并返回 `E_WALL_THICKNESS_UNFIT`，建议用户减小墙厚、扩大体量或显式选择实心；不得代替用户把空心改为实心。

**影响**

直接违反 `USER_EXPLICIT` / `AI_PLANNED` 不得被静默替换的仓库级约束。provenance 与实际参数互相矛盾，下游无法再识别这是一次设计覆盖。

**测试缺口**

- 缺少 repair 对 `USER_EXPLICIT`、`AI_PLANNED`、`TECHNICAL_DEFAULT` 三种来源的矩阵测试。
- 现有测试验证“能编译”，没有验证“显式失败语义保留”。

**修复建议**

1. repair 必须通过 `DesignProvenance` / `designSources` 判断是否可修改。
2. 对显式或模型规划且不可变的墙厚/hollow 冲突，停止改写并让 validator 返回 gap。
3. 只允许对缺失或明确可修改的技术默认值做 fit。
4. 增加显式实心 opt-out 测试，证明用户主动选择 solid 时仍可正常生成。

---

### F-07（P2）Python 漏推导隐式楼层 band

**当前 HEAD 状态**：**已修复并复验通过。** [resolved_geometry.py:74](../python_backend/app/services/resolved_geometry.py#L74) 现在按 `max(4, envelope/count)` 推导隐式 band；当前 `floor_count=4, height=8` 探针返回 `required=16`、`fits=false`。

**基线证据**

- [resolved_geometry.py:73](../python_backend/app/services/resolved_geometry.py#L73) 在没有显式 `floor_height` 时把 `band` 设为 0。
- [resolved_geometry.py:75](../python_backend/app/services/resolved_geometry.py#L75) 因此不生成 `floor_ys_local`，[resolved_geometry.py:81](../python_backend/app/services/resolved_geometry.py#L81) 把 `fits` 设为 true。
- [building_contract.py:1557](../python_backend/app/services/building_contract.py#L1557) 只在 `required > 0` 时添加楼层诊断。
- Java [ResolvedFloorLayout.java:56](../src/main/java/com/formacraft/common/generation/component/util/ResolvedFloorLayout.java#L56) 在 `floor_count>0` 且无显式层高时使用 `max(minStoreyBand, height/floorCount)`。

**最小复现**

`MASS_MAIN 8×8×8`，`floor_count=4`，不提供 `floor_height`。

**实际结果**

```json
{
  "floor_ys_local": [],
  "floor_layout_fits": true,
  "available_floor_layout_height": 8,
  "required_floor_layout_height": 0
}
```

Java 则推导 `band=4`、`need=16`、`fits=false`。

**预期结果**

Python 与 Java 使用相同公式，并在 `required=16 > available=8` 时报告契约诊断。

**影响**

Python 规划/规范化阶段会漏掉本应发现的楼层溢出，直到 Java 编译才失败，削弱能力修复与透明诊断链路。

**测试缺口**

- [test_resolved_geometry.py:38](../python_backend/tests/test_resolved_geometry.py#L38) 的 shared cases 没有覆盖“有 floor_count、无 floor_height”的隐式 band 溢出。
- 现有 overflow 测试显式提供 `floor_height`。

**修复建议**

1. Python 显式镜像 Java：`explicit > 0` 优先，否则 `floor_count>0` 时 `max(4, envelope/count)`。
2. `ground_clear_height` 使用与 Java 相同的需求公式。
3. 楼层 Y 循环在越过 envelope 后停止，与 Java 保持一致。
4. 增加 Java/Python 共享 golden cases，而不是各自维护一份期望。

---

### F-08（P2）Python multi-mass envelope 总是包含父 envelope

**当前 HEAD 状态**：**仍存在。** [resolved_geometry.py:110](../python_backend/app/services/resolved_geometry.py#L110) 仍总是加入父 envelope；当前两个显式 ADD child 探针仍得到 Python 10×10，而 Java UNION 为 9×8。

**当前 HEAD 证据**

- [resolved_geometry.py:103](../python_backend/app/services/resolved_geometry.py#L103) 的 `resolve_mass_parts` 总是先把父 envelope 放入 parts。
- [resolved_geometry.py:158](../python_backend/app/services/resolved_geometry.py#L158) 的 `multi_mass_geometry` 对所有 parts 求矩形并集 envelope。
- Java [MassBooleanComposition.java:624](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L624) 只有在“没有 y=0 UNION base 且存在非 UNION op”时才自动补父 envelope。
- [building_contract.py:1404](../python_backend/app/services/building_contract.py#L1404) 的尺寸验收直接消费 Python 的 `envelope_local`。

**最小复现**

- 父 envelope：`10×10×8`。
- 两个显式 `ADD` child：`6×6×8 @ (0,0)` 与 `6×6×8 @ (3,2)`。

**实际结果**

- Python envelope：宽 10、深 10。
- Java CSG UNION：宽 9、深 8。

**预期结果**

显式 ADD-only CSG 已有 y=0 base，父 envelope 不应再额外加入；Python 与 Java 应得到相同的 9×8 包围盒。

**影响**

明确的尺寸要求可能被误判为不匹配，或反向接受一个 Java 实际不会生成的 envelope。Python contract 的“通过”不能代表 Java 几何可通过。

**测试缺口**

- Python L 形/普通 multi-mass 测试保留父 envelope 是正确的，但没有区分“普通 stepped tiers”与“显式 ADD-only CSG”。
- 没有 Java/Python envelope 对照用例。

**修复建议**

1. 先实现与 Java 一致的 CSG 路由判定，再决定父 envelope 是否加入。
2. 普通 stepped tiers 保留父 envelope；显式 CSG 按 `partsFromMassesParam` 的 base 规则处理。
3. 将 envelope 测试改为跨语言共享 fixture，并覆盖无 base、有 base、非 UNION、空 masses。

---

### F-09（P2）Python 忽略布尔运算，将 INTERSECT/SUBTRACT 当矩形并集

**当前 HEAD 状态**：**仍存在。** [resolved_geometry.py:169](../python_backend/app/services/resolved_geometry.py#L169) 仍把每个 part 直接追加为正向矩形，循环不读取 operation；当前 UNION + INTERSECT 探针仍得到 Python 宽 12，而 Java 交集宽 4。

**当前 HEAD 证据**

- [resolved_geometry.py:158](../python_backend/app/services/resolved_geometry.py#L158) 的 `multi_mass_geometry` 遍历 parts 时只读取 shape/pattern 和 dimensions，不读取 `operation` / `op`。
- [resolved_geometry.py:169](../python_backend/app/services/resolved_geometry.py#L169) 把每个 part 都追加为正向矩形。
- Java [MassBooleanComposition.java:468](../src/main/java/com/formacraft/common/generation/component/util/MassBooleanComposition.java#L468) 按 UNION、SUBTRACT、INTERSECT 顺序更新体素累加器。

**最小复现**

- 父 envelope：`8×8×4`。
- `UNION 8×8×4 @ x=0`。
- `INTERSECT 8×8×4 @ x=4`。

**实际结果**

- Python envelope：`x=-4..8`，宽 12。
- Java 交集 domain：`x=4..7`，宽 4。
- 两者深度均为 8。

**预期结果**

Python 至少应报告与 Java 一致的交集 envelope；若暂不支持三维布尔求交，应返回 `capability_gap`，不能静默按并集计算。

**影响**

交集、减法、空 domain 和 offset 语义在 Python 阶段全部失真。尺寸验收、outline 和任何消费 `multi_mass_geometry` 的后续规划逻辑都可能基于错误平面做决定。

**测试缺口**

- Python 测试只有矩形并集/L 形轮廓，没有 UNION/SUBTRACT/INTERSECT 序列。
- 没有“交集为空”与“减法后 envelope 变化”的跨语言用例。

**修复建议**

1. 在 Python 实现有序布尔运算；若只做二维契约，至少正确计算 XZ envelope/outline，并明确三维限制。
2. 对暂不支持的算子返回能力缺口，而不是标记为 `rectangular_union`。
3. 增加 UNION、内部 SUBTRACT、边界 SUBTRACT、部分 INTERSECT、空 INTERSECT、多级运算测试。
4. 保持 `coverage_status=parameters_only` 的语义，不能用近似结果伪装成精确 domain。

---

### F-10（P3）楼层默认值 canonical 文档漂移

**当前 HEAD 状态**：**仍存在。** [CANONICAL_BUILDING_PLAN.md:90](../docs/architecture/CANONICAL_BUILDING_PLAN.md#L90) 在当前复验快照仍写 `≥1 / technical default 3`，与 Java 最小 band 4 不一致。

**当前 HEAD 证据**

- [CANONICAL_BUILDING_PLAN.md:90](../docs/architecture/CANONICAL_BUILDING_PLAN.md#L90) 写的是 `envelope/floor_count (≥1) → technical default 3`。
- [ResolvedFloorLayout.java:56](../src/main/java/com/formacraft/common/generation/component/util/ResolvedFloorLayout.java#L56) 实际使用 `max(minStoreyBand, height/floorCount)`。
- [InteriorSpaceDefaults.java:18](../src/main/java/com/formacraft/common/generation/component/util/InteriorSpaceDefaults.java#L18) 定义最小净高 3，[InteriorSpaceDefaults.java:38](../src/main/java/com/formacraft/common/generation/component/util/InteriorSpaceDefaults.java#L38) 因此最小 storey band 为 4。
- 无 `floor_count` 时，`defaultStoreyHeight` 对 height≥8 返回 band 5，否则返回 band 4，而不是固定 3。

**影响**

文档是生成 authority 与 review contract 的一部分。漂移会让后续实现者按错误默认值修复 Python、测试或生成器，扩大 parity 偏差。

**修复建议**

在确认 canonical 规则后更新文档，并增加文档公式与实现常量的对照检查；不要为了让文档通过而降低 Java 的最小净高约束。

---

## 5. capability_gap 与失败语义汇总

| 场景 | 当前 HEAD 行为 | 期望行为 |
|---|---|---|
| 单 SUBTRACT | **已执行 CSG** | 执行 CSG 或明确 gap |
| 非法 `xor` | **仍未捕获 `IllegalArgumentException`** | `E_MASS_CSG_OP_UNSUPPORTED` gap |
| TOWER/GATE fold host 不支持 | **仍无 gap，satellite 被跳过** | 执行 domain clip 或 host gap |
| 显式墙厚不可拟合 | **仍被改成 solid，无 gap** | `E_WALL_THICKNESS_UNFIT` |
| 非零 minY 导致 span 不足 | **已使用 authored envelope，不再误报** | 使用 authored envelope 判断 |
| 灯光写入 carve void | **已被写范围拒绝** | 写范围拒绝 |
| Python 隐式楼层溢出 | **已报告 `required=16 > available=8`** | 与 Java 一致的 contract 诊断 |
| Python 不支持布尔语义 | **仍静默近似为并集** | 精确计算或 capability gap |

---

## 6. 测试与验证证据

### 6.1 干净基线静态门禁

在 detached worktree 的 `96067395` 基线上执行：

```text
python scripts/check_architecture.py
python scripts/check_generation_entrypoints.py
python scripts/check_design_authority_invariants.py
python scripts/check_dead_code.py
python scripts/check_unreachable_types.py
python scripts/check_unused_interface_methods.py
```

结果：

```text
Java package boundaries: 0 known debt reference(s), 0 new
Generation entrypoints OK (12 Java, 5 Python; symbols/methods checked)
Design authority invariants OK
Dead-code scan OK (15 zero-consumer types, all allowlisted)
Unreachable-type scan OK (0 unreachable types, all allowlisted)
Unused-interface scan OK (0 never-invoked methods, all allowlisted)
```

**说明**：静态门禁通过只表示既有规则未检出新增违规，不代表跨层几何语义正确；本报告六个 P1 都发生在门禁未覆盖的运行时接缝。

### 6.2 既有 Java 定向测试

执行：

```text
./gradlew.bat test
  --tests com.formacraft.common.generation.component.util.MassBooleanCompositionTest
  --tests com.formacraft.common.generation.component.util.ResolvedFloorLayoutTest
  --tests com.formacraft.server.compiler.FloorGeometry0232Test
  --tests com.formacraft.server.compiler.MassShell0231Test
  --tests com.formacraft.server.compiler.MassHarden0221Test
  --tests com.formacraft.server.compiler.MassBooleanSamplesTest
```

结果：**66 tests，0 failures，0 errors，0 skipped**。

| 套件 | 测试数 |
|---|---:|
| MassBooleanCompositionTest | 7 |
| ResolvedFloorLayoutTest | 4 |
| FloorGeometry0232Test | 18 |
| MassBooleanSamplesTest | 5 |
| MassHarden0221Test | 17 |
| MassShell0231Test | 15 |

### 6.3 审查专用最小反例

在干净基线临时 worktree 中加入 `ModuleReviewAdditionalReproTest`，六个测试全部通过，即六个缺陷均被稳定复现：

1. `singleNestedSubtractIsSilentlyIgnored`
2. `invalidNestedOperationEscapesCompilerAsUnhandledException`
3. `defaultLightingWritesIntoCsgCarveVoid`
4. `carvedLowerStoreyUsesPostCsgSpanAndLosesAllFloors`
5. `towerHostFoldSkipsSatelliteButTowerGeneratorIgnoresCsg`
6. `userExplicitWallThicknessIsSilentlyRemovedAndBodySolidified`

最终 JUnit XML：`tests=6, failures=0, errors=0, skipped=0`。这些测试断言的是当前缺陷行为，用于证明问题存在，不是应长期保留的期望；修复后应改为断言正确行为。

### 6.4 Python 定向与 parity 探针

执行：

```text
python -m pytest -q tests/test_resolved_geometry.py tests/test_building_contract.py
```

结果：**39 passed**。

另在干净基线上直接调用 `resolved_geometry`，验证：

- 隐式楼层：`floor_ys=[]`、`required=0`、`fits=true`，而 Java 推导 `need=16`。
- 两个显式 ADD child：Python envelope 10×10，Java UNION 9×8。
- UNION + INTERSECT offset：Python envelope 宽 12，Java 交集宽 4。

对当前 HEAD `f05b4c9c` 复验后：隐式楼层已返回 `floor_ys=[0,4]`、`required=16`、`fits=false`；两个 multi-mass 案例仍分别为 10×10 与宽 12，F-08、F-09 未修复。

### 6.5 复验快照 Java 期望行为探针

在临时 worktree 中加入 `ModuleReviewCurrentReproTest`，直接断言修复后的正确行为。`4365db33` 与随后主工作树的 `f05b4c9c` 均执行同一组六个探针。

通过的三项：

1. `singleNestedSubtractNowExecutes`：domain 与最终 patch 都移除目标格，F-01 不再复现。
2. `protectedCarveVoidNowRejectsLightingPlacement`：protected void 被写范围拒绝，默认灯光不再回填，F-03 不再复现。
3. `raisedUpperStoreyNowKeepsAuthoredFloorAnchor`：上部体量在 `y=4` 输出楼板且无 overflow，F-04 不再复现。

按正确行为断言后失败的三项：

| 探针 | 失败证据 | 结论 |
|---|---|---|
| `invalidNestedOperationShouldBecomeGap` | `Unexpected exception thrown: IllegalArgumentException: E_MASS_CSG_OP_UNSUPPORTED: xor`；栈为 `parseOpStrict:718 → needsCsg:267 → BuildingGeometryContext.putMass:103 → ComponentPlanCompiler.compile:281` | F-02 仍存在 |
| `towerFoldShouldCarveOrReturnGap` | `TOWER host must consume the folded SUBTRACT domain ==> expected: <false> but was: <true>` | F-05 仍存在；没有 gap，塔心仍为实体 |
| `explicitWallThicknessShouldRemainAuthoredAndReturnGap` | `expected: <1> but was: <null>`；日志同时记录 `solidify + drop wall_thickness=1` | F-06 仍存在 |

JUnit XML 汇总：`tests=6, failures=3, errors=0, skipped=0`。Gradle 以 `:test FAILED` 结束是预期结果：失败来自“正确行为尚未实现”的断言，不是编译失败或环境故障。另有三个已修复项通过，因此不能把该失败集合表述为全量测试回归。

同一当前 HEAD `f05b4c9c` 的六项静态门禁也全部通过：

```text
Java package boundaries: 0 known debt reference(s), 0 new
Generation entrypoints OK (12 Java, 5 Python; symbols/methods checked)
Design authority invariants OK
Dead-code scan OK (15 zero-consumer types, all allowlisted)
Unreachable-type scan OK (0 unreachable types, all allowlisted)
Unused-interface scan OK (0 never-invoked methods, all allowlisted)
```

### 6.6 全量测试复核

全量测试在主工作树执行期间存在并行未提交改动，因此结果仅作为仓库健康度背景，**不作为纯 `96067395` 基线结论**。

| 套件 | 全量结果 | 失败项 | 单独复跑 |
|---|---|---|---|
| Java `./gradlew.bat check` | 3755 tests completed，1 failed，5 skipped | `ComponentSourceBindingTest.selectedRecipeUsesBPinsReceiptAndEditingRetainsIt`，`AccessDeniedException` | 干净基线单独复跑通过，1 test / 0 failure |
| Python `python -m pytest -q` | 1315 passed，1 failed，1 skipped | `test_custom_loop_serves_after_aborted_connections`，后端 30 秒未启动 | 单独复跑通过，1 passed in 26.33s |

两个全量失败都表现为环境/时序波动，单独复跑通过；没有证据表明它们由本模块的几何缺陷引起。Java 权限失败仍建议在 CI 中关注 Windows 临时目录清理与文件占用。

---

## 7. 审查期间的并行提交与当前 HEAD

初始审查在 detached clean worktree 的 `96067395` 上进行。审查期间主工作树出现了并行未提交改动，随后被提交为：

- `c713b012d feat(compiler): 实现 Phase 02.3.3 节点修复与步进域生成`
- `4365db33c docs(architecture): 更新架构文档记录 02.3.3 交付成果`
- `f05b4c9c3 fix(floor-layout): 区分 ground_clear 与 soft floor_height 的 clamp 策略`

本报告没有撤销、覆盖或创建这些提交。为避免把已修复问题误报为现存缺陷，先在短路径 detached worktree 中对 `4365db33` 做完整复验；该 worktree 随后切换到主工作树最新的 `f05b4c9c`，再次执行同一组六个 Java 探针、六项静态门禁、39 个 Python 定向测试和三组 parity 探针。两轮 Java 结果完全一致，当前状态以 `f05b4c9c` 为准。

| 初始发现 | 当前复验结果 |
|---|---|
| F-01 单布尔算子 | 已修复，探针通过 |
| F-02 非法 op 逃逸 | 仍存在，期望行为探针失败 |
| F-03 灯光回填 carve void | 已修复，探针通过 |
| F-04 post-CSG span 楼层锚点 | 已修复，探针通过 |
| F-05 TOWER/GATE fold 路由 | 仍存在，TOWER 探针失败 |
| F-06 显式墙厚被改写 | 仍存在，期望行为探针失败 |
| F-07 Python 隐式楼层 band | 已修复，parity 探针通过 |
| F-08 Python 父 envelope | 仍存在，parity 探针确认 |
| F-09 Python 布尔运算 | 仍存在，parity 探针确认 |
| F-10 文档漂移 | 仍存在 |

因此，本报告的**当前问题总数与修复建议以 `f05b4c9c` 为准**；`96067395` 的完整证据用于保留发现过程和回归背景，`4365db33` 的结果用于确认并行修复的阶段性效果。

---

## 8. 待验证风险（不计入确认问题）

以下风险在阅读中发现，但未完成最小复现，建议后续单独验证：

1. **非 CSG domain 构建失败后的 AABB fallback**  
   [ComponentEmitPass.java:1408](../src/main/java/com/formacraft/server/compiler/ComponentEmitPass.java#L1408) 在 domain 失败时按 `ResolvedMassPart` AABB 创建无 domain 的 volume。大型 L/U/courtyard 可能因此重新把空洞当实体。需要构造超过 domain 预算或解析失败的最小案例。
2. **缓存顺序与 normalizeBody**  
   `BuildingGeometryContext` 可能先按原 component 缓存 domain，generator 随后因 `floor_height > authored height` 规范化 body。尚未复现 stale domain，但建议验证缓存键是否包含最终 normalized geometry。
3. **malformed protected void 坐标**  
   `protectedVoidKeys` 对 malformed entry 的处理可能产生 `(0,0,0)` 保护格。该风险影响范围小，但会造成难以定位的“原点不可写”。

---

## 9. 修复优先级与验收建议

### 9.1 建议顺序

1. **先修复当前失败语义与设计权威**：F-02、F-06。确保非法 op 不逃逸、显式墙厚不被静默改写。
2. **修复当前几何路由一致性**：F-05。保证每个被接受的 TOWER/GATE 布尔计划都有真实消费者或明确 gap。
3. **统一当前 Java/Python multi-mass 契约**：F-08、F-09。优先共享 fixture 和有序布尔语义，避免 envelope/outline 继续漂移。
4. **更新 canonical 文档**：F-10，明确隐式 band、authored envelope 与 post-CSG span 的区别。
5. **保留已修复项的回归保护**：F-01、F-03、F-04、F-07 已通过当前复验，应并入正式测试，防止后续重构回退。

### 9.2 最低验收矩阵

- 单个 `SUBTRACT`、单个 `INTERSECT`、显式 flag + 单 part。
- 非法 op：nested、peer-fold、缓存预热；断言 gap、空 patch、无异常。
- TOWER/GATE host：支持时 domain 被消费；不支持时明确 gap。
- carve void：默认 pipeline 后仍无 PLACE/REMOVE，真正 exterior pad 仍可放置。
- 楼层：正/负非零 minY、底部全 carved、楼层落入空洞、ground clear overflow。
- 墙厚：`USER_EXPLICIT`、`AI_PLANNED`、`TECHNICAL_DEFAULT`、显式 solid opt-out。
- Python/Java：隐式 band、父 envelope 路由、UNION/SUBTRACT/INTERSECT、空 domain。
- 开放式请求：不使用任何 preset/typology 的 novel mass composition 仍可生成；失败时返回能力缺口，不回退默认建筑。

### 9.3 真实游戏验收

自动测试不能替代 Minecraft 运行时验证。修复后至少应手工确认：

- 中庭/塔心 carve void 中没有灯具、链条或意外方块。
- 上部体量各层楼板位于正确 Y，玩家可通行且头净高足够。
- 预览、确认、撤销的 patch 集合一致。
- 邻居更新不会导致悬挂灯具掉落或结构异常。
- 存档重载后 domain-derived 装饰不会重新填入空洞。

---

## 10. 审查限制与最终结论

- 未执行真实 Minecraft 客户端/服务器世界验收。
- 未进行性能压测；本报告不评价 250k voxel 预算下的实际延迟与内存曲线。
- 全量 Java/Python 结果来自存在并行改动的主工作树；纯基线证据来自六项静态门禁、66 个 Java 定向测试、39 个 Python 定向测试、六个反例和三组 parity 探针。
- 未修改业务代码、提示词、normalizer、compiler、router、fallback 或 assembly repair，因此没有产生新的设计决策或 before/after 生成计划；F-06 中的 before/after 是反例揭示的既有 repair 行为。
- 本报告没有新增 keyword/enum/preset/heuristic，也没有把测试期望改成硬编码 AI 设计。

**最终判断（针对 `f05b4c9c`）**：BuildingMass CSG 的核心 domain、carve-void 写保护、非零 minY 楼层锚点和 Python 隐式楼层推导已在并行提交中得到修复，并在最新复验 HEAD 上再次通过探针。当前剩余高风险集中在三处接缝：非法 op 仍未转成 capability gap、TOWER/GATE fold 仍没有真实 CSG 消费者、显式墙厚仍被静默实心化；此外 Python multi-mass 仍不实现布尔语义。应优先修复这些 authority/失败边界，而不是继续增加建筑 preset 或关键词规则。
