# Phase 02.4.3-B.0 — Roof Surface Capability & Profile Entry Gate

日期：2026-12-04。开发基准：`2518e2c74f54ae8f1b00b6fbcf827963a57716fc`。
本轮只完成 B.0；不实现 B.1 曲面、独立重檐或文化模板。未改原始捕获计划、Golden、质量门槛或白名单。

## Task 1 — Geometry-Based Capability Resolution

复现依据：基准 validateParameters 以 plan_pattern / roof_region_mask 字段存在直接拒绝坡度，
同时漏掉 shape 和 PlanPatternCatalog 的别名。新增 scalarPitchUsesActualDomainNotPresenceOfShapeFields
经 ComponentPlanCompiler 检查矩形 NONE pattern、完整矩形 mask，以及 octagon/circle/rounded_rect、
l-shape/ring/corner 和缺一个角的实际 mask。

保留编译前置 parameters 的严格语法校验。删除字符串能力判断；实际能力检查位于宿主绑定之后、
GenerationHub 之前，以 ComponentFootprintMask → ResolvedFootprint 的实际 contains 域为准。
已有解析器内部复用 FootprintShapeCatalog / PlanPatternCatalog，没有增加形状关键词表。
生成器直接调用也使用同一个 validateSurfaceParameters，阻止绕过生产入口。

完整 AABB 矩形域支持现有采样行程，字段名称及是否显式绑定 mask 不影响结果。
有缺角、孔洞或曲线边界的实际域在明确标量坡度时给出 E_ROOF_PARAMETER_UNSUPPORTED，
保留现有 NATIVE/MASKED、无标量坡度的执行路径。未扩展逐面坡度，也不把非矩形屋顶改成其他形式。
预算检查先于全域遍历；ResolvedFootprint / OutlineClass 提供诊断分类。

## Task 2 — L-Shaped HIP Profile Capability

基准 generateLShapedHip 已在 authoredRise 缺失时调用 sampleRoofProfile → StyleRoofGeometry.profile。
验证器却按 plan_type=l_shape 提前拒绝非线性参数。移除这一人工限制，保留其他专用剖面的能力边界。

生产测试 lHipProfilesExecuteThroughProductionWithFullCoverageAndTranslation 遍历：
linear / curved / gothic，宽度 21/22、深度 16，悬挑 0/1/2，NE 非对称缺角；明确高度 6。
检查峰顶 Y=9、完整合法投影、所有占用方块六邻接连通（含谷线）、精确 stone_brick 方块族，
以及 Slot=(23,7,−11) 后逐列高度和每个最终 BlockState 一致。不同剖面必须产生不同最终高度场。
另有既有终态材质、占用、保护区域及表面连续性验证器运行；未因该能力放宽门禁。

矩阵中的 HIP/profile 仍为 CONDITIONAL，条件现在包含通过上述生产验证的原生 L 形路径。
不是把所有特殊形状或所有专用高度场一并标记为通用曲线支持。

## Task 3 — Effective Roof Layer Resolution

基准合约只读结构化 bool/tier，生成器却在求高后重新读取 features；该判断差异确实存在。
新增 effectiveParameters，在进入参数校验、坡度求解、厚度约束之前解析有效层数。
generator、binding、parameterGap 和 continuity audit 共用该结果；移除生成器晚期的第二个层数决策。

仅当两个结构化字段都缺失时，兼容已有精确标记 double_eave / double-eave / 重檐 / 多层屋檐 / 叠檐，
标为 COMPILER_INFERRED。明确 false 或 tier=1 总是优先，不再解析任意自然语言句子的重檐意图。
旧描述性 features 不作为新的结构化建筑权威；自然语言应由 LLM 转为参数。

实际生产用例证明：精确重檐提示+明确坡度返回不支持；提示+明确厚度返回既有
E_ROOF_THICKNESS_UNSUPPORTED；明确 false / 1 + 提示可以执行单层坡度；仅有精确提示的合法
历史两层执行与明确 tier=2 的终态高度场一致。没有实现新的独立多层屋面。

## Task 4 — Cross-Field Design Provenance

bool/tier 先逐字段别名归一，再比较跨字段来源。低权威非 authored companion 被高权威明确值淘汰；
两个 authored 决策矛盾仍返回可定位冲突，不利用技术优先级偷偷选择一个 AI 设计。
明确 height 同样可淘汰不适用的技术 pitch，明确 pitch 淘汰技术 height；原计划保持不变。

宿主继承：同等级局部值可以细化宿主；低等级局部技术默认不能覆盖宿主明确设计。
mergeParameters 返回统一重验后的执行副本，保留获胜字段来源。
生产继承测试还发现 compiler_suppressed_roof 的 synthetic none 带着原宿主来源参与合并。
roofDesignHost 在唯一原始宿主存在时，从现有计划恢复该屋顶字段和来源，仍用已解析的宿主位置/尺寸；
不将禁用宿主重复 emit 的内部开关当成建筑设计，也不修改原计划或另建权威数据。
匿名宿主可能已由 prepare 分配了新 ID，找不到唯一原始对象时同样移除合成 none 的继承权威，
回到既有缺省解析；新增匿名主体用例，并复测原有基础/立面和 OffThreadPlanCompileGuardTest。

roof_type 比较复用 RoofTypeCatalog.parameterIdentity，仅用于同义词相等判断；保留选中原 token。
hip/庑殿、gable/gabled、硬山/yingshan、xieshan/irimoya、double_gable/双坡被测。
硬山和普通 gable 仍不同，不能仅按 RoofTypeKind 相等抹去端部裁剪或低坡变体。

前后例：USER_EXPLICIT double_eave=false + TECHNICAL_DEFAULT eave_tiers=2，
原来失败；现在执行单层。两个 USER_EXPLICIT 或两个 AI_PLANNED 的 false/2 仍失败。
USER_EXPLICIT height=6 + TECHNICAL_DEFAULT pitch=45 的卷棚，原来会被不适用的 pitch 阻断；
现在保持原生卷棚高度，不擅自换屋顶。

## Task 5 — Legacy Feature Authority

未向 positiveFeature 增加修饰词/否定语言规则。结构化 type、height、profile、overhang、axis、tiers
优先于旧 features；测试 no decorative flying eaves、not a double eave roof、不采用重檐、无需飞檐、
不需要飞檐、正向旧标记和未知混合文化描述，在明确结构化参数下终态不变。

仍须退出的遗留分支：StyleRoofGeometry.identity 的 feature/genome 文化拼接；缺省 profile/defaultRise；
无明确 roof_type 的风格推断；hasRoofFeature/positiveFeature 的缺省悬挑与装饰提示；
PlanIntentFidelityRepair 的旧未标记计划补全。本轮未广泛重构这些逻辑，风险审计仍为 WARN。

## Task 6 — CapabilityGap to AI Repair

实际追踪：ComponentPlanCompiler / RoofDesignValidator → AssemblyCompileDiagnostics →
LlmPlanPreviewBuilder.CompiledBuildArtifact → reportCapabilityGap。现有自动修复通过
FlatRoofRepairGuard.canRequest → OrchestratorClient.requestFlatRoofRepair → guarded candidate → 同一预览重编译，
只接受 E_FLAT_ROOF_HOST_COVERAGE，并由 originalRoofGap 保证最多一次。
FBD 的修复入口针对程序计划，并不是通用 components 屋顶参数修复。

**核查结果：这三个新 roof parameter 错误码尚未接入自动 LLM 局部修复。**
因此本轮不声称玩家可自动得到修复后的方案，也未编造 Provider 实测或新建第二套修复架构。
现有 guard 对这些错误返回 false，即零次自动重试，不会形成无限循环。
需要后续在现有受保护 proposal 协议中扩展屋顶参数能力，届时仍须保留用户锁定字段并重走完整预览。

已修复的可确认缺陷：ParameterFault.gap(Component) 保留 component_id、host_id、精确参数路径、
original_parameters、design_sources、dimensions、parameter_support 和修正建议/边界策略。
编译前语法、跨域合并和绑定后表面能力均在通用路由异常适配之前生成该诊断。
测试从真实生产失败提取 INVALID / CONFLICT / UNSUPPORTED 三类结果，经实际 Jackson JSON 协议往返，
确认身份、来源与路径未丢失，并确认现有平顶 guard 不会错误接管。没有运行模拟或在线 LLM 修复成功用例。

## Task 7 — Phase B.1 Geometry Design

已完成 [通用坡面剖面设计说明](ROOF_PROFILE_B_1_DESIGN.md)：
连续 evaluate(t)、分段举折 knot、端点约束、采样/量化、割线坡度、坡面角色、谷线接合及未来二维翼角场。
只定义必要接口和能力边界；没有实现新曲面、JSON 权威或文化模板。

## Production evidence and regression

最终批次为原有 31 + 新增 4，共 **35 个生产样本、96 张 PNG、35 份完整 gzip JSON**。
[样本清单](samples/phase_02_4_3_b_0/manifest.json)、[指纹与门禁核验](samples/phase_02_4_3_b_0/verification.json)、
[逐体素历史比较](samples/phase_02_4_3_b_0/regression-comparison.json)均已落盘。
导出器在发布前拒绝缺项、多项、过期源码/输入和冻结几何漂移；没有刷新 Golden 的绕过入口。

| 新样本 | 最终全体素 | 屋顶体素 | 屋顶实际 Y |
|---|---:|---:|---|
| BG01_lhip_curved | 1248 | 534 | 4–9 |
| BG02_explicit_single_layer | 1472 | 676 | 4–13 |
| BG03_roof_type_synonyms | 1380 | 760 | 4–9 |
| BG04_inherited_authority | 1380 | 760 | 4–9 |

冻结 Phase 02.4.2.5-B **18/18**、Phase A **27/27**、Phase A.1 **31/31** 的完整
finalVoxels 逐项一致（含精确 BlockState / role / writer / host），这些集合重叠，不累加。
所有样本 source/input/renderer 指纹重新计算匹配；manifest 数量与 gzip 实际占用一致。
BG01 的 [屋顶图](samples/phase_02_4_3_b_0/BG01_lhip_curved_axon.png)和
[完整建筑图](samples/phase_02_4_3_b_0/BG01_lhip_curved_building.png)沿用既有渲染器。
体素立方体不能替代 Minecraft 方块模型验收。

### Java full regression

JDK 22、缓存 Gradle 9.1.0 / Fabric Loom 1.11.8：
`build constraintParityTest --offline --console=plain`，**BUILD SUCCESSFUL**。
日志 `tmp-roof-b0-complete-final.log`。

- 主 test：**4,210 项，0 failures / 0 errors，6 skipped**；实际通过 4,204 项。
- userStylePackTest：4/4 PASS，覆盖主任务中隔离运行的 4 项跳过。
- Constraint Parity：200/200 PASS。
- 最终源码强制重编译后的定向回归：42/42 PASS，日志 tmp-roof-b0-recovery-final.log。
  包含 B0 8 个测试方法、A1、匿名主体、基础/立面和并发编译回归；与主任务重叠，不累计。

其余两项主任务跳过分别为当前 Windows 无法创建符号链接、需显式启用的 Golden 写入器。
本轮未启用 Golden 写入。构建仍有现存弃用和 Loom 源码重映射警告，最终任务成功退出。
首轮全量回归揭示的匿名宿主 synthetic none 问题已修复；既有失败测试的期望未改，完整重跑验证。

### Python full regression

`python -m pytest tests -q --basetemp ../build/pytest-b0 --junitxml ../build/test-results/python/pytest-b0.xml`：
**1,316 passed、1 skipped、1 warning**。跳过为平台符号链接限制，warning 为现有依赖弃用提示。
日志 tmp-roof-b0-python.log；未修改后端生产逻辑。
`python_backend/tools/spec_contract_smoke.py`：PASS，日志 tmp-roof-b0-smoke.log。

### Architecture Gate

工作流 19 条脚本 + panel line budget，**20/20 exit=0**，日志 tmp-roof-b0-architecture-final.log。
最终文档另行复核 active docs / dead symbols / archive banners / panel budget。

### Quality Gate

`python -m eval.ci_gate --quick`：golden_scenarios、diversity_ci、diversity_negative、assembly_repair_negative、
constraint_parity、shape_fixtures **6/6 PASS**，日志 tmp-roof-b0-quality.log。
quick 模式的后端 unit 步骤由上述独立全量 pytest 覆盖；未修改门禁阈值或捕获计划。

### Evidence exporter tests

`scripts/test_export_composite_roof_evidence.py`：**6/6 PASS**，日志 tmp-roof-b0-export-tests.log。
新增 B0 完整样本集合保护；历史冻结漂移、缺项/残留和资源/夹具/构建输入失效保护继续通过。
复现：完整 Java 测试后运行 `python scripts/export_composite_roof_evidence.py --phase b0`。
渲染依赖 matplotlib/numpy 仅用于证据工具，未加入游戏/后端运行时依赖。

最终生产源码 SHA-256：`3f2b636948f56229b34c931649565e9402a7de6e291abe3664fd646b67131542`。
完整证据输入 SHA-256：`52e8195d7ae6e35ec0fbbeead3ea35211189c68924008cf73541308cd72b6340`。


保留成功冻结几何与非法历史捕获的正确拒绝两个不同验收范围；不以样本一致宣称所有旧计划均可建造。

## Design authority acceptance

已应用仓库 formacraft-design-authority-audit 技能，并复核其六份架构来源。

| Finding | File:line | Rule/branch | Owner | Classification | User impact | Remedy | Test |
|---|---|---|---|---|---|---|---|
| Actual domain | RoofGeometryContract.validateSurfaceParameters / ComponentEmitPass | full sampled rectangle | Java execution | GEOMETRY | no false rectangle rejection or irregular pitch claim | bound mask query | B0 domain matrix |
| L HIP | RoofGeometryContract.validateParameters | native sampler | User/LLM curve | GEOMETRY | existing curve executes | remove artificial exclusion | B0 L profile occupancy |
| Layers | effectiveParameters | exact legacy markers only when absent | structured user/model outranks hint | NONBINDING_HINT | one decision before solve | shared parsed tier | B0 feature/tier/pitch/thickness |
| Sources | parameters / mergeParameters / roofDesignHost | cross-field provenance | user/model | FORMAT_REPAIR | low default cannot defeat authored intent | resolve sources on copy | B0 cross-field/inheritance |
| Type aliases | RoofTypeCatalog.parameterIdentity | existing operation synonyms | user/model | FORMAT_REPAIR | synonyms agree, hard ends survive | compare identity, retain selected token | B0 aliases + A1 hard ends |
| Repair diagnostics | ParameterFault.gap / compiler | retain context, bound retry | Java safety | HARD_CONSTRAINT | specific failures remain actionable | structured context, no generic conversion | B0 compiler/JSON + guard rejection |
| Missing-field style | StyleRoofGeometry / legacy hints | existing cultural inference | legacy default | existing DESIGN_OVERRIDE risk, WARN | residual bias when fields missing | disclosed, not expanded | explicit parameter metamorphic tests |

新增 inventory 6 项，无删除；无新建筑 enum/preset/关键词路由、无新设计默认值。
唯一兼容层数来自已有精确 marker，COMPILER_INFERRED，仅在结构化字段均缺失时适用，显式关闭已测。
设计权威修复 PASS / 既有缺省风格与尚未接入的通用屋顶 AI 修复 WARN。

## CI and stopping point

GitHub connector 独立核实基准提交的 [Actions Run 47257353613](https://github.com/Theopote/FormaCraft_Mod/actions/runs/47257353613)：
architecture / java / python / quality 均 completed / success。
这不代表本轮未提交工作区的远程 CI；本代理未提交或推送。
未运行 Minecraft 真机、在线 Provider 或玩家预览/确认/应用交互；体素图不等于真实楼梯/台阶模型。
完成 B.0 后停止，等待 B.1 验收。

## Source locations

- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:159` — `public CapabilityGap gap(Component`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:224` — `private static boolean equivalent`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:294` — `public static Map<String,Object> effectiveParameters`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:305` — `public static Map<String,Object> mergeParameters`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:368` — `public static void validateParameters`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofGeometryContract.java:414` — `public static void validateSurfaceParameters`。
- `src/main/java/com/formacraft/common/generation/component/util/RoofTypeCatalog.java:69` — `public static String parameterIdentity`。
- `src/main/java/com/formacraft/server/compiler/ComponentSatelliteAligner.java:601` — `static Component alignRoofToMass`。
- `src/main/java/com/formacraft/server/compiler/ComponentSatelliteAligner.java:739` — `private static Component roofDesignHost`。
- `src/main/java/com/formacraft/server/compiler/ComponentEmitPass.java:217` — `// GEOMETRY: bound footprint capability`。
- `src/main/java/com/formacraft/server/network/LlmPlanPreviewBuilder.java:191` — `if (originalRoofGap == null`。
- `src/main/java/com/formacraft/server/compiler/FlatRoofRepairGuard.java:32` — `private static boolean eligible`。
- `src/test/java/com/formacraft/server/compiler/RoofSurfaceEntryB0Test.java:14` — `class RoofSurfaceEntryB0Test`。
