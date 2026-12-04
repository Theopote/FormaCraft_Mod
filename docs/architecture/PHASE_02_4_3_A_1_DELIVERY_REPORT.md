# Phase 02.4.3-A.1 — Roof Parameter Contract & Design Fidelity Hardening

日期：2026-12-04。开发基准：`b97bde0b5290a34539415024fa5b4363a2d81940`。
范围仅为 A.1；不进入 Phase B，不增加屋顶形式、建筑关键词路由、风格模板、白名单或 Golden 更新。

## 设计权威与主路径

用户 / LLM 的现有 `LlmPlan.components[].params` 是设计输入；Java 负责解析、硬约束和确定性几何。
保持 LlmPlan → compiler/router → BlockPatch → preview/confirm/undo。
`RoofGeometryContract` 扩展原有参数契约，不创建并行设计计划。`ApexGeometry` 只是只读派生几何事实，
不能授予放置权限，也不能自行增高、增加宝顶或重新选择屋顶类型。

## 问题、根因与修复

### Task A — Roof Pitch Geometry

原 `RoofPitchGeometry.resolveRise` 使用短边一半，并将高差当成占用高度；方向、悬挑和生成器的 N−1 约定不同步。
现在 `SlopeRuns` 表达扩展跨度、解析脊向和各面行程；`halfRun` / `fullRun` / `xieshanEndRun` 同时供求解器和生成高度场使用。

- GABLE / 硬山 / 悬山：垂直脊向的采样半行程 floor((跨度−1)/2)。
- HIP：距最近主脊的半行程；旋转到非自然长脊方向尚不支持，明确诊断。
- SHED：指定东西或南北方向的完整行程（跨度−1），执行器、求解器和尺寸校验共用 shedAcrossWidth。
- XIESHAN：主坡半行程及端坡四分之一跨度；标量坡度约束主坡，端坡由同一总高差求得。
- PYRAMID：保存 X/Z 两个面行程；不同面行程要求同一个标量坡度时拒绝，不偷偷取短边。
- 已派生的重檐、非矩形域和专用剖面不宣称支持统一标量坡度，返回能力诊断，等待未来逐面契约。

`roof_height=N` 是坡屋面含檐口与峰顶的标高跨度（不要求每个 Y 都有实体方块）；檐口到最高采样标高差 ΔY=N−1。
从坡度求 N=round(run×tan(pitch))+1。高度和坡度同时明确时容许 1 层量化误差，超出报冲突；
明确值优先于技术默认值。曲线坡面使用檐口—峰顶割线坡度，不承诺局部切线或楼梯方块碰撞面角度。
显式坡度缺省悬挑为 0，禁止风格提示扩张实际行程；历史无坡度的缺省行为保留。

前后计划输入不变，例如 `20×10, gable, ridge_axis=z, pitch=45, overhang=0`：
旧算法按短边得到高度约 5；现在采样行程 9，高差 9，占用高度 10。
同尺寸 `axis=x`：采样行程 4，高差 4，占用高度 5。`overhang=2, axis=z`：行程 11，高差 11，高度 12。
SHED `20×10, overhang=1, pitch=45`：东西高差 21，南北高差 11。
不是把一个 Math.min 改成 Math.max；验证、求高和高度场共享行程函数。

### Task B — Double Eave Design Fidelity

旧重载用每层长宽重选脊向。`generateDoubleEaveRoof` 现在接收已解析方向，并传入上下双坡面。
硬山端部裁剪使用同方向。测试在上层自己的边界内单独检查最高层延伸方向，避免下层大屋面掩盖上层错误。
`double_eave`、`eave_tiers` 及别名合并校验，false 不再提前绕过 tiers=3 / tiers=2 的非法或冲突检查。
只修复既有派生两层执行；未实现独立多层屋面架构。

### Task C — Parameter Capability Matrix

矩阵来自生产 `RoofGeometryContract.parameterSupport`，由遍历全部 RoofTypeKind 的测试导出。
SUPPORTED 表示直接执行；CONDITIONAL 表示受下列条件约束；NOT_APPLICABLE 表示类型没有该语义；
UNSUPPORTED 表示当前执行器缺少能力。显式但不能执行的值会失败，不因字段保留而报告成功。

条件：

- height：FLAT 是历史一层平板的包络预算，物理厚度只支持 1；其余为各原生高度场的标高预算。
- pitch：只接受已绑定矩形主坡的契约；PYRAMID 需两面行程相等，六角 / 不规则、专用剖面及重檐均不冒充逐面支持。
- ridge：HIP 仅其自然长脊方向；SAWTOOTH 绑定已有锯齿坡向执行，若与 sawtooth_axis / glazing 方位矛盾则诊断；无方向脊的穹顶、攒尖等显式指定时诊断。
- thickness：单层 GABLE/HIP 可选 1..64，受体素预算约束；FLAT 仅 1，其他及双层拒绝。
- profile：GABLE/DOUBLE_GABLE/XUANSHAN/常规 HIP/XIESHAN/PYRAMID 执行线性和幂曲线。
  JUANPENG/SHED/SALTBOX/BELLCAST 等仅接受额外线性恒等变换；曲线仍由原生剖面定义。
  nonlinear generic profile 被诊断为不适用，未强行把卷棚正弦替换为通用幂函数。
- double/tier：false / 1 是明确关闭；true / 2 仅既有 GABLE/DOUBLE_GABLE/XUANSHAN/HIP/XIESHAN。
- roof_curve / corner_lift：尚无对应组件执行器，返回 E_ROOF_PARAMETER_UNSUPPORTED。

状态缩写：S=SUPPORTED，C=CONDITIONAL，N=NOT_APPLICABLE，U=UNSUPPORTED。

| RoofTypeKind | roof_height | roof_pitch_degrees | ridge_axis | overhang | roof_thickness | roof_slope_profile | double_eave | eave_tiers | roof_curve | corner_lift |
|---|---|---|---|---|---|---|---|---|---|---|
| FLAT | C | N | N | S | C | C | C | C | U | U |
| GABLE | S | C | S | S | C | C | C | C | U | U |
| DOUBLE_GABLE | S | C | S | S | U | C | C | C | U | U |
| HIP | S | C | C | S | C | C | C | C | U | U |
| XIESHAN | S | C | S | S | U | C | C | C | U | U |
| XUANSHAN | S | C | S | S | U | C | C | C | U | U |
| PYRAMID | S | C | N | S | U | C | C | C | U | U |
| CONE | S | N | N | S | U | C | C | C | U | U |
| DOME | S | N | N | S | U | C | C | C | U | U |
| MANSARD | S | N | N | S | U | C | C | C | U | U |
| SAWTOOTH | S | N | S | S | U | C | C | C | U | U |
| SHED | S | C | N | S | U | C | C | C | U | U |
| GAMBREL | S | N | N | S | U | C | C | C | U | U |
| BARREL_VAULT | S | N | N | S | U | C | C | C | U | U |
| ONION_DOME | S | N | N | S | U | C | C | C | U | U |
| STEEP_THATCH | S | N | N | S | U | C | C | C | U | U |
| JUANPENG | S | N | S | S | U | C | C | C | U | U |
| SALTBOX | S | N | S | S | U | C | C | C | U | U |
| JUANPENG_YINGSHAN | S | N | S | S | U | C | C | C | U | U |
| JUANPENG_XUANSHAN | S | N | S | S | U | C | C | C | U | U |
| BUTTERFLY | S | N | S | S | U | C | C | C | U | U |
| CROSS_GABLE | S | N | S | S | U | C | C | C | U | U |
| HEMISPHERICAL_DOME | S | N | N | S | U | C | C | C | U | U |
| POINTED_DOME | S | N | N | S | U | C | C | C | U | U |
| BELLCAST | S | N | S | S | U | C | C | C | U | U |
| BELLCAST_HIP | S | N | N | S | U | C | C | C | U | U |

### Task D — Pyramid Apex Semantics

原高度场的最高标高平台与连续顶点混为一谈。保留四面高度场和全部体素，只把原 apex 布尔改称 topBand。
在现有 RoofSurfaceQuery 派生 ApexGeometry：连续 X/Z、设计峰顶 Y、最近晶格候选位置（pack3）及来源说明。
奇数中心 1 候选、偶数轴允许 2 / 4 候选；它们不是整片量化平台。终态裁剪刷新保留该事实而不重新猜峰。

生产测试覆盖 40/41×15、高度 2/6、linear/curved/gothic；检查完整投影覆盖、六邻接连通、奇偶中心、平台与顶点候选区别、不增高，
并验证 Slot=(23,7,−11) 后中心及峰顶坐标同步平移。不人为放置额外尖顶方块。
原生六坡面和既有 MASKED 四面执行范围不扩展，不声称已实现宝顶绑定或完整屋脊网络。

### Task E — Validation, Aliases and Provenance

统一入口 `RoofGeometryContract.parameters` 在副本上解析，原计划不变。
缺省高度的验证与宿主绑定共享 supplyMissingHeight：仅在缺失时以 TECHNICAL_DEFAULT 写入局部执行副本，
不在绑定之前提前提升高度，保留被冻结的复合屋顶技术默认执行顺序。
RoofDesignValidator、RoofFoundationEmitSupport、RoofGenerator、RoofCompositionPlanner 和表面查询共用解析规则。
编译入口只在权威遗漏处理后提前验证语法，避免后续旧辅助函数把非法数值转为有效缺省值；
`ParameterFault` 在编译边界转换为包含 path / parameter / parameter_support 的 CapabilityGap，失败无成功 Patch。

历史布尔 overhang 标记按 FORMAT_REPAIR 保留：true 表示未指定距离、继续既有缺省路径，false 明确转换为 0；不把 true 当成非法米制距离，也不把 false 当成缺失。
明确高度禁止被楼梯材质加高；TECHNICAL_DEFAULT 高度仍允许既有技术补全，二者分开。

SALTBOX 的专用长坡方向与明确 ridge_axis 不一致时同样报冲突；缺失脊向时，派生元数据必须随专用坡向。
SAWTOOTH 缺失脊向保持既有锯齿方向，不用长宽关系生成一个新默认；其明确脊向与专用采光/坡向不一致时诊断。

别名同一来源等级冲突时报 E_ROOF_GEOMETRY_CONFLICT；USER_EXPLICIT > AI_PLANNED / 未标记输入 >
COMPILER_INFERRED / DERIVED_GEOMETRY > TECHNICAL_DEFAULT。低等级失效别名不能击败高等级明确值。
宿主继承值与局部屋顶覆盖通过同一别名组融合，保留各字段来源。
NaN / Infinity、非法整数小数、溢出、null、未知脊向 / 曲线及层数都进入结构化诊断。
GABLE/HIP/六角 PYRAMID 以及 CONE/DOME 的尺寸不足不再静默转 FLAT；专用双坡必须在已解析的横坡方向至少有 3 个采样格，SHED 所选方向必须有正行程。共享面积 / 工作量限制阻止溢出和不可执行展开。

### Task F — Legacy Style Authority Audit

仍有遗留缺省分支，审计结论为 WARN，不宣称已全面退出风格推断：

- StyleRoofGeometry.identity：styleProfile、features、genome culture 拼接为缺省身份。
- StyleRoofGeometry.profile：缺省 Chinese/Thai/Gothic/Japanese/Hui 选择幂指数；明确 profile 在前优先。
- StyleRoofGeometry.defaultRise：未明确高度时 Gothic/Thai/Japanese/Modern 比例影响推断高度。
- RoofGenerator.resolveRoofType：无明确 type 时仍保留风格 / 特征推断；明确类型先行。
- RoofGenerator.hasRoofFeature / isDoubleEave：legacy hints 仍存在，本轮加入局部否定检查并保护明确参数。
- 缺省 flying_eaves / dougong 仍是悬挑与檐下装饰近似，不等同于翼角或飞檐曲面。
- PlanIntentFidelityRepair 仍有未标记旧计划的 intent 补全分支；本轮保护已锁定 type、明确 bool/tier 和脊向别名。
- GothicBellTowerFidelityRepair 曾把全局 spire / 尖顶扩散到主厅与侧翼：按宿主约束屋顶修复，
  并保护锁定屋顶类型及已经指定的高度。历史原始钟楼 JSON 不改写、不加例外名单。

这些是被保留并披露的缺省启发式，不是新增文化模板。本轮修复已确认的设计覆盖与参数冲突。

## Task G — Production regression and voxel evidence

全部关键新增断言经过 ComponentPlanCompiler → 最终占用导出路径，不仅调用辅助方法。
新增 RoofParameterContractA1Test 共 16 个测试方法，内部遍历不同尺寸、方向、曲线、参数来源和非法输入。
20×10、axis=z、45° 同时明确 height=10 成功，height=5 返回 E_ROOF_GEOMETRY_CONFLICT，
防止“求高和验证一起沿用短边错误”被同源断言掩盖。

最终导出 [31 个样本清单](samples/phase_02_4_3_a_1/manifest.json)、31 份完整 `.json.gz` 和 80 张图。
文件包含精确终态 BlockState、writer、roof surface、实际执行输入及源/资源/测试/构建输入指纹。
[独立批次核验](samples/phase_02_4_3_a_1/verification.json)逐个重新计算 geometry / sample input 指纹，
核对 manifest 计数，并确认所有文件对应当前源码和输入。

| 新样本 | 最终全体素 | 屋顶体素 | 屋顶实际 Y 范围 | 检查目的 |
|---|---:|---:|---|---|
| PC01_gable_pitch | 1502 | 864 | 4–15 | 方向 / 坡度 / 悬挑 |
| PC02_shed_pitch | 1187 | 516 | 4–25 | SHED 指定坡向 |
| PC03_double_gable_axis | 2084 | 1484 | 4–11 | 两层明确脊向 |
| PC04_pyramid_apex_plateau | 2696 | 1554 | 4–9 | 连续顶点与量化平台 |

PC04 为 41×15、高度 6 的低矮长方攒尖：最高采样平台有 5 格，连续中心只有一个最近晶格候选；
不新增方块、不增加高度。可查看 [高度和完整剖面](samples/phase_02_4_3_a_1/PC04_pyramid_apex_plateau.png)。
PC03 的 [完整屋顶占用图](samples/phase_02_4_3_a_1/PC03_double_gable_axis_axon.png)展示上下层保持明确短边脊向。
已检查这两类渲染，坐标和标记均来自生产证据；图像是体素立方体，不是游戏模型截图。

[逐样本回归比较](samples/phase_02_4_3_a_1/regression-comparison.json)：
冻结 Phase 02.4.2.5-B **18/18**、上一阶段 Phase A **27/27** 的完整 finalVoxels 逐项一致，
包括精确方块状态与归属，不只比较方块数量。FR02_T 的缺省高度补全顺序得到保留，仍为原始 632 个终态体素。
所有历史证据目录、捕获计划及 Golden 均未修改。

生产源码 SHA-256：`cf4bf983e2d287a6c5d3b01aea579c7c9848f06e0441cd2595c65f811541647a`。
完整证据输入 SHA-256：`cfabb59671b0e956013f3b24a00756a21628bc7f68c154e1b9ab2689d6ad059f`。
复现：完整 Java 测试后运行 `python scripts/export_composite_roof_evidence.py --phase a1`，
需要 matplotlib/numpy；未向游戏运行时或后端增加这些依赖。

### Historical captures and contract changes

原始捕获 JSON 及 Golden 文件均未改写。重放验收区分成功编译与准确拒绝：

- `latest_3.normalized`、`oct17_late_2.normalized` 原文同时 overhang=2 / eave_overhang=1。
  ComplexBuildRetest 对所有捕获统一检查原始参数语法；若存在矛盾，要求生产编译为空且 code / path 与原始参数诊断一致。
  这不是按样本名增加例外，也不允许它们被选一边后报告成功。
- `live-2250-230712` 同样存在悬挑别名矛盾；改为明确验证 E_ROOF_GEOMETRY_CONFLICT。
  原有其他有效徽派窗封闭测试保持运行。
- `ingame_20261027_0105/011057` 的双坡是 7×2、overhang=0；`live-1027-000302`
  与 `live-20261025-pavilions` 的连廊双坡也横跨 2 格、明确 height=2。
  无正的整数采样爬升行程，因此原计划必须 replan，不能恢复静默平顶来使回放变绿。
  三份原始计划经共同断言验证输入本身的尺寸缺陷、生产空输出、精确诊断及输入未被修改。
- 旧 shallowStairGablePromotes 测试改为测试“缺失高度”的技术默认；新增明确 height=3
  的实际编译测试证明 Java 不会擅自加高。未把 AI 设计改成 Java 期待的设计。
- Bellcast/Mansard 的不支持重檐测试检查结构化参数 path，替代旧异常文本子串。

## Java full regression

使用 JDK 22、缓存 Gradle 9.1.0 / Fabric Loom，运行 `build constraintParityTest --offline --console=plain`：
**BUILD SUCCESSFUL**。日志 `tmp-roof-a1-complete.log`。

- 主 test：4,202 项，0 failures / 0 errors，6 skipped（4,196 项实际通过）。
- userStylePackTest：4/4 PASS，隔离启动测试覆盖主任务中对应的 4 项跳过。
- constraintParityTest：200/200 PASS。
- 最终补充证据任务 roofA1EvidenceAcceptance：73/73 PASS，覆盖 7 个生产测试类与全部 31 个证据样本；
  日志 `tmp-roof-a1-evidence-acceptance.log`。该任务使用本地临时 init script，重用正式 test 的输出和 runtime classpath，
  不替换或放宽生产门禁。

完整构建已包含最终生产实现。其后仅在现有测试方法内补充明确 height/pitch 成功与冲突断言，
并复测上述 73 项、重新生成全部证据；未继续改动生产源码。这 73 项与主任务重叠，不累计为新增独立测试数量。
计数和跳过原因已固化到 verification.json，也可复核 build/test-results 下各任务 XML。

剩余主任务跳过：CommunityServiceConfigTest 的符号链接检查在当前 Windows 环境不可用；
Phase2GoldenDigestCaptureTest 是需要显式开启的 Golden 写入器，本轮保持关闭。
构建中有现存弃用及 Loom 源码重映射警告，未影响成功退出。

## Python full regression

`python_backend/.venv/Scripts/python.exe -m pytest tests -q --basetemp ../build/pytest-a1 --junitxml ../build/test-results/python/pytest-a1.xml`
（从 python_backend 目录使用 ./.venv 路径）：**1,316 passed、1 skipped、1 warning**。
日志 `tmp-roof-a1-python.log`；warning 为依赖弃用提示。无后端生产逻辑修改。

## Architecture Gate

工作流 19 条架构脚本及 panel line budget 共 **20 项全部 exit=0**，日志 `tmp-roof-a1-architecture-complete.log`。最终文档另行通过活动文档、死符号、归档标记和面板门禁复核。

## Quality Gate

`python -m eval.ci_gate --quick`：golden_scenarios、diversity_ci、diversity_negative、assembly_repair_negative、constraint_parity、shape_fixtures **6/6 PASS**，日志 `tmp-roof-a1-quality-complete.log`。全量后端测试单独覆盖 quick 跳过的 unittest 步骤；未修改门禁脚本或阈值。

## Constraint Parity

正式 Gradle constraintParityTest **200/200 PASS**，quick Quality Gate 的 patch/build parity 也通过。`python_backend/tools/spec_contract_smoke.py` 输出 PASS，日志 `tmp-roof-a1-smoke.log`。

## Evidence export tests

`scripts/test_export_composite_roof_evidence.py`：5/5 PASS。
A.1 要求恰好原 27 + PC01..04 共 31 个样本；缺项、多项、残留、资源/夹具/构建输入变更均拒绝。
导出前额外逐体素核对冻结的 18 个复合屋顶；任何 drift 直接中止，不发布新批次。
不放宽源指纹或终态所有权校验，原 Phase A 快照不覆盖。

## CI result

通过 GitHub connector 独立核实基准 b97bde0 的 push run
[47134939153](https://github.com/Theopote/FormaCraft_Mod/actions/runs/47134939153)：
architecture / java / python / quality 四项 completed / success。
这只证明基准提交，不能作为当前未提交工作区的远程 CI 证据。本代理未提交或推送。

## Design authority acceptance report

已使用 `.cursor/skills/formacraft-design-authority-audit/SKILL.md`，读取其要求的六份架构文档。

| Finding | File:line | Rule/branch | Owner | Classification | User impact | Remedy | Test |
|---|---|---|---|---|---|---|---|
| Pitch / axis | RoofPitchGeometry / RoofGenerator | sampled runs | User/LLM design, Java execution | GEOMETRY | actual pitch follows selected face | shared run functions | A1 pitch production cases |
| Alias / source | RoofGeometryContract.parameters | exact enum/alias groups | User/LLM | FORMAT_REPAIR | malformed/conflicting intent cannot disappear | validate copy, preserve precedence | A1 invalid/aliases/source |
| Small dimensions | RoofGenerator / contract | executable run / budget | Java safety | HARD_CONSTRAINT | no silent FLAT substitute | structured gap | A1 impossible forms |
| Double layers | RoofGenerator.generateDoubleEaveRoof | inherited axis | User/LLM | GEOMETRY | both tiers retain direction | pass parsed axis | A1 upper tier / hard ends |
| Specialty params | RoofGeometryContract.parameterSupport | operation capability enum | Java executor | HARD_CONSTRAINT | no ignored explicit curves | explicit unsupported / conditional diagnostics | all 26 types + specialties |
| Apex / plateau | RoofSurfaceQuery.apexGeometry | continuous center / lattice | User/LLM dimensions | GEOMETRY | no false multiple design apexes | derived facts, zero writes | A1 parity / translation |
| Features / tower | RoofGenerator / PlanIntent / GothicBellTower | legacy hints | user/model outrank hint | NONBINDING_HINT | no negative feature activation or foreign roof replacement | negate/scope/preserve | A1 culture/negation + retained tower |
| Missing geometry | legacy style branches listed above | style proportions / curves | legacy Java default | WARN: existing DESIGN_OVERRIDE risk when unlabelled/missing | residual bias | explicitly disclosed, no expansion | explicit geometry metamorphic tests |

验收结论：本阶段明确参数保真与生产回归 **PASS**；遗留缺省风格权威审计 **WARN**，范围如 Task F 所列，不宣称全面消除。新增 inventory 条目 8 项，无删除；不新增 preset / typology / building enum。
既有未知词、否定、用户覆盖、AI 值保持、显式遗漏和 preset opt-in 由全量套件继续验证。

## Limitations and stopping point

未运行 Minecraft 真机或在线 LLM provider，不用体素立方体图替代真实 BlockState 模型验收。
标量坡度不等于曲面局部角度；独立逐面坡度、独立多层厚度、举折、翼角上翘、三维檐线、屋脊网络未实现。
HIP 非自然脊向、非矩形标量坡度、长方攒尖等坡度矛盾、专用通用曲线和未实现 lift/curve 都须诊断。
复合屋顶和保护/事务/终态门禁不扩展能力、不降阈值。
完成 A.1 后停止，不自动进入 Phase 02.4.3-B。

### Subsequent remote CI closure — 2026-12-04

A.1 已作为 `2518e2c74f54ae8f1b00b6fbcf827963a57716fc` 提交。
通过 GitHub connector 独立核实 [Run 47257353613](https://github.com/Theopote/FormaCraft_Mod/actions/runs/47257353613)：
architecture / java / python / quality 四项 completed / success。上文“未提交工作区”是交付当时状态；
本条只补充 A.1 的提交后证据，不替代后续 B.0 工作区的本地或远程验收。

## Source locations

- `src/main/java/com/formacraft/common/generation/component/util/RoofPitchGeometry.java:24` — `public static int halfRun`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofPitchGeometry.java:32` — `public static SlopeRuns slopeRuns`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofPitchGeometry.java:56` — `public static int resolveRise(RoofTypeKind`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:230` — `public static Map<String,Object> parameters`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:298` — `public static ParameterSupport parameterSupport`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:320` — `public static void validateParameters`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:359` — `public static void validateDimensions`。
- `src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java:1111` — `private void generateDoubleEaveRoof`。
- `src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java:333` — `public static int normalizeStairRoofRise`。
- `src/main/java/com/formacraft/common/generation/component/impl/RoofGenerator.java:1848` — `private static boolean positiveFeature`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceQuery.java:41` — `public record ApexGeometry`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofSurfaceQuery.java:44` — `public static ApexGeometry apexGeometry`。
- `src/main/java/com/formacraft/server/compiler/PlanIntentFidelityRepair.java:391` — `NONBINDING_HINT: locked`。
- `src/main/java/com/formacraft/server/compiler/PlanIntentFidelityRepair.java:512` — `boolean directionalRidge`。
- `src/main/java/com/formacraft/server/compiler/GothicBellTowerFidelityRepair.java:57` — `NONBINDING_HINT: a tower`。
- `src/main/java/com/formacraft/server/compiler/GothicBellTowerFidelityRepair.java:197` — `private static Component repairRoof`。
- `src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java:144` — `FORMAT_REPAIR validation after`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofPitchGeometry.java:27` — `public static boolean shedAcrossWidth`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:381` — `public static void supplyMissingHeight`。
