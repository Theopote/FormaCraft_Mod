# Phase 02.4.3-A - Traditional Roof Foundation Audit & Entry Gate

## 范围与结论

基线：`58922b99aa2bfea81c909474a8aec691aa370ae6`。本轮只审查现有传统屋顶、
修复确定的基础错误并建立生产基线。复合屋顶的 18 个既有样本保留回归；
不开放 Level-3、任意角度求交或独立檐口扩展器，不在本轮实现完整飞檐和重檐系统。

**本轮基础审查与入口修复：PASS（本地限定验收）。** 新改分支未引入设计替换或隐藏模板。
**WARN：** 既有缺省风格推断、真实飞檐曲面、独立多层屋面及真机观感仍属下述边界，
不将基础编译样本等同于完整传统营造算法验收。

## A0 - 复合屋顶收口与远程 CI

已通过 GitHub 连接器核实基线提交的 push 构建
[47031312340](https://github.com/Theopote/FormaCraft_Mod/actions/runs/47031312340)：
architecture、quality、java、python 四项均 success。旧最终报告的远程待确认状态已更新。
此结果只属于基线，不代表本轮尚未发布的工作区修改已通过远程 CI。

## A1 / A2 - 公共保护和厚度入口

- 终态天空通道检查移入 FinalSpatialValidator，检查所有实际非空气占用，按每个空间的
  Space.evaluate 使用终态 writer、host 和 semanticRole；不再以 ROOF writer 作为拒绝条件。
- 有限保护体积仍按实际 XYZ 检查。OPEN_TO_SKY 从各 XZ 列的最低指定 Y 向上检查，
  不向下投影。重叠空间各自独立授权；允许一个空间不代表允许另一个空间。
- 明确 allow_component_ids、allow_roles 和 RESERVE 的宿主绑定继续有效。
  未知终态归属按 GENERIC 检查，不凭装饰名称或材质授予通行。
- RoofHostBinding 的 GENERIC 与生产 ROOF 的真实保护角色一致；不存在名为 ROOF 的
  SemanticRole。其有限体积及向上通道现在同时尊重显式允许列表。
- 坐标加减使用 long 中间值，变换后的 X、Y、Z 及天空起点 Y 都检查 pack 范围。
  绑定超界返回 E_ROOF_PROTECTION_COORDINATE，不包装成成功。
- thickness 别名和 roof_thickness 统一值与来源；明确别名优先于技术默认的规范字段，
  两者均为明确设计时规范字段优先。规范化复制 map，不修改原始计划。
- 普通单层 GABLE/HIP 的显式 1..64 层竖直壳机制保留；TECHNICAL_DEFAULT 不启用薄壳。
  平屋顶明确厚度 1 正常生成；大于 1 返回 E_ROOF_THICKNESS_UNSUPPORTED，
  等待室内净空／支撑占用约定，绝不静默生成一层。
- 重檐和专用曲面明确厚度暂不支持，返回诊断，禁止把多个独立屋面重建为最高一列。

## A3 - 现有传统屋顶能力矩阵

以下“生产”均指 LlmPlan → ComponentPlanCompiler → ComponentEmitPass →
UnifiedGeneratorRouter → RoofGenerator → 最终占用和质量门。枚举存在不等于通过验收。

| 形式 / 实际路径 | footprint 与坡面 | 脊、檐、曲线 | 材质 / 厚度 / 多层 | 本轮边界与证据 |
|---|---|---|---|---|
| 硬山 yingshan → GABLE | 矩形，双坡高度场 | 线状正脊，山墙端齐墙，侧檐遵从悬挑 | 完整计划 BlockState；显式单层壳；独立山墙封闭 | TR01_yingshan；修复原先与悬山同端部悬挑 |
| 悬山 xuanshan → XUANSHAN | 矩形双坡 | 正脊及端部悬挑；缺省悬挑为旧式推断 | 专用类型显式厚度暂诊断；历史填充保留 | TR01_xuanshan；明确 0 不得被默认 2 覆盖 |
| 庑殿 wudian → HIP | 矩形四坡，长宽不等时长脊 | 正脊、四向坡，StyleRoofGeometry 可采样剖面曲线 | GABLE/HIP 显式壳适用；无独立翼角曲率执行器 | TR02_wudian，16×20；不是完整传统营造比例模型 |
| 歇山 xieshan → XIESHAN | 矩形，中部双坡和端部四坡的 min 交接 | 中段正脊、端坡转换；无独立山花构件网络 | 原填充／楼梯；显式专用厚度诊断 | TR03_xieshan，20×16；过小尺寸失败，禁止退为 FLAT |
| 四角攒尖 pyramid → PYRAMID | 矩形四面按各自跨度归一化向中心收敛 | 方形和长方形中心顶点／偶数中心平台 | 既有材料；专用壳厚度诊断 | TR04_pyramid + TR04_rectangular_pyramid；修复长方形误用 HIP 长脊 |
| 六角攒尖 pyramid + HEXAGON | 既有六边界法向距离场，实际 hex 掩码 | 六面向中心收敛；离散化可形成小顶台 | 既有材料与填充；无通用多边形层契约 | TR05_hexagon，17×15；修复绑定掩码丢失 HEXAGON 元数据 |
| 卷棚 JUANPENG / JUANPENG_YINGSHAN / JUANPENG_XUANSHAN | 专用拱形双坡剖面 | 连续离散曲脊，硬山卷棚端部齐墙 | 材料状态保留；专用厚度诊断 | TR06_juanpeng；曲线来自现有专用剖面，不宣称任意曲线参数 |
| 旧 double_eave GABLE/HIP/XIESHAN/XUANSHAN 路径 | 两个 inset frame + 中间檐带 | 两次曲面生成，层间尺寸／高度是旧推导值 | 不是独立语义屋面层；明确厚度诊断 | TR07_double_eave 仅既有路径基线；独立重檐几何留待 D 阶段 |
| OCTAGON / 其他掩码上的 PYRAMID | 保留既有四面高度场按精确域裁剪的 MASKED 组合 | 四面仍收敛到中心，不能把这种裁剪当作八坡或任意多面求解 | 不是 native 八面攒尖能力 | 既有 clock-tower 回放保持成功；真正八面及通用多面坡冻结 |
| ChineseHallRoofGenerator | 显式 tailiang / typology 执行路径的辅助算法 | 自有 curve/cornerLift 和山墙处理 | PlannedBlock 辅助输出，与主 ROOF 不是同一能力 | 现有 ChineseRoofFormsTest 是 helper 测试；不冒充上述生产样本 |
| HouseRoofGenerator / 传统固定 typology builders | 显式兼容／固定执行器 | 自有样式参数 | 不能作为开放请求的默认模板 | 不改路由、不新增 preset；本轮不扩展兼容架构 |

其他枚举（SHED、GAMBREL、MANSARD、BARREL_VAULT、ONION_DOME、STEEP_THATCH、
BELLCAST、BELLCAST_HIP、CROSS_GABLE、DOME、CONE、SAWTOOTH 等）维持已有回归，
不因出现在 RoofTypeCatalog 就被列为传统屋顶全面支持。圆／八角穹顶不是八角攒尖。

基础设施职责：RoofGeometryContract / RoofPitchGeometry 解析计划字段及高度一致性；
ResolvedFootprint / ComponentFootprintMask 控制实际占用及保留的形状元数据；
StyleRoofGeometry 负责既有剖面采样；RoofVoxelQuality / 最终 shape、continuity 门禁检查
覆盖和连通性；RoofSurfaceQuery 提供真实表面绑定证据。未引入第二套屋顶架构。

## A4 / A5 - 设计权威审计与几何修复

用户／LLM 决定形式、坡度、高度、悬挑、曲线、材料及层数；Java 只执行几何与必要约束。
主路径、Python 提示／规范化、显式 preset 路由保持不变。

| Finding | File:line | Rule/branch | Owner | Classification | User impact | Remedy | Test |
|---|---|---|---|---|---|---|---|
| 最终通道只看屋顶 | FinalSpatialValidator.java:138 | Space.evaluate | 用户空间用途 / Java 约束 | HARD_CONSTRAINT | 非屋顶可能封闭天空 | 所有 writer 按真实 XYZ 和终态角色检查，保留每空间例外 | 多 writer、后处理、跨宿主角色、生产负例 |
| 坐标平移溢出 | RoofHostBinding.java:45 | Protection.translated | Java 坐标 | HARD_CONSTRAINT | 起点 Y 或轴变换可能溢出 | long 中间值，全部轴范围验证 | pack 上界、int 溢出、反向原点 |
| 别名误作默认 | RoofGeometryContract.java:124 | canonicalThicknessParams | 用户 / LLM | FORMAT_REPAIR | 明确厚度被错误当作默认 | 保留所选字段值与来源，不改原 map | USER_EXPLICIT / AI_PLANNED / default；生产两层壳 |
| 平板厚度忽略 | RoofGenerator.java:178 | authored thickness gate | 用户 / LLM | GEOMETRY | 要求两层却输出一层 | 一层正例，大于一层明确诊断 | flat 1 / 2；rf10 严格断言 |
| 重檐最高列压缩 | RoofGenerator.java:178 | doubleEave thickness gate | 用户 / LLM | GEOMETRY | 下层屋面可能丢失 | 未支持厚度在重建前拒绝 | gable / xieshan 重檐厚度负例 |
| 默认悬挑覆盖计划 | RoofGenerator.java:92 | authoredOverhang | 用户 / LLM | GEOMETRY | 0 或 1 被风格强制外扩 | 缺失才默认，终态不超过明确边界 | 0 opt-out；FB02；楼阁一格悬挑 |
| 硬山端部误悬挑 | RoofGenerator.java:234 | exact hard-gable literal | 用户 / LLM | GEOMETRY | 硬山与悬山没有端部区别 | 已选硬山形式端部齐墙 | TR01 两类端部与对称性 |
| 六角元数据丢失 | ComponentFootprintMask.java:19 | ResolvedFootprint explicit mask | 用户 / LLM | GEOMETRY | 六边界坡面被矩形路径绕过 | 保留形状，精确掩码决定占用 | TR05 完整生产及平移 |
| 长方形攒尖长脊 | RoofGenerator.java:1322 | generatePyramidRoof | 用户 / LLM | GEOMETRY | 攒尖产生 HIP 长脊 | 各跨度归一化，四面中心收敛；保留 MASKED 组合 | 奇偶长宽中心顶点；原始钟楼回放 |
| 未知曲线 / 层数忽略 | StyleRoofGeometry.java:26 | profile / isDoubleEave | 用户 / LLM | GEOMETRY | 参数未执行却报告成功 | 未知曲线、专用 lift、未支持层数诊断；false 优先 | not_curved / tiers=3 / corner_lift / single tier |
| 歇山脊向忽略 | RoofGenerator.java:1085 | resolveGableAlongDepth | 用户 / LLM | GEOMETRY | 明确方向不驱动几何 | 使用计划轴；long 选择实际长边 | x/z 实际屋脊跨度；long alias |
| 小歇山退为平顶 | RoofGenerator.java:1083 | generateXieshanRoof | 用户 / LLM | GEOMETRY | 改变了计划屋顶形式 | 尺寸不适用返回诊断 | height=1 负例 |

新增分支仅涉及明确几何操作、字段别名、范围预算和已有几何类型。没有新增建筑关键词、
类型枚举、preset 或请求分类器。硬山 alias 清单沿用 RoofTypeCatalog 已接受的明确 roof_type，
不是对用户原文进行建筑名称路由。明确剖面名沿用已有可执行曲线的 exact literal。

默认只在字段缺失时适用：本轮未增加建筑设计默认值。厚度数字 1 保持 TECHNICAL_DEFAULT，
测试证明其不启用薄壳；overhang=0 和 double_eave=false 都是明确退出。

计划字段 before/after 示例：

- `thickness=2, design_sources.thickness=USER_EXPLICIT` → 执行 map 中的
  `roof_thickness=2, source=USER_EXPLICIT`；原始计划不变。
- `roof_type=xuanshan, overhang=0` → 形式和数值不变，几何不再擅自外扩 2 格。
- `roof_type=flat, roof_thickness=2` → 原计划保留，E_ROOF_THICKNESS_UNSUPPORTED；
  不生成一格并假装完成。
- `roof_type=gable, double_eave=true, thickness=2` → 明确能力缺口；不抹去下层表面。
- `shape=hexagon, roof_type=pyramid` → 掩码仍精确限定占用，HEXAGON 元数据继续进入六面算法。

库存变更：DESIGN_DECISION_INVENTORY.md 新增 Phase 02.4.3-A 段落，无删除旧条目。

## A6 / A7 / A8 - 生产基线与严格证据

全部 TR 正例通过完整 ComponentPlanCompiler。各样本验证最高点、最高占用脊／顶层的实际连通性、悬挑边界、实际终态归属、
对称性及非零 XYZ 平移的完整状态一致性；硬山／悬山断言不同端部边界，奇偶长方形攒尖
断言中心顶点而不是长脊。FB01 加上真实 EXECUTED 贴墙结果，FB02/03 分别检查上下屋面的
实际悬挑范围，不以参数存在代替几何执行证据。原有接缝及非参与构件保持门禁不降低。

复用 CompositeRoofEvidence 和 scripts/export_composite_roof_evidence.py，输出到
`samples/phase_02_4_3_a/`。保留原 18 个历史证据，另导出同一冻结源码的回归及传统样本。
导出器严格要求预期样本完整且无额外生产样本；拒绝旧输出残留。

除 Java 主源码指纹、真实 executedInput、几何和 renderer 指纹外，新增证据输入指纹，
覆盖 Java 测试、main/test resources、config、Python eval fixtures 和 Gradle 构建配置。
缺少样本、旧输出和 fixture/resource/build 改变的拒绝行为有独立导出器测试。

终态 writer、host、semanticRole 为真实生产证据；当前主生成器没有为每个体素持续保留
“表层／填充／山墙／屋脊／装饰”子角色。因此这些子角色明确标为未分类，不根据材质猜测，
也不将最高列误称为已证明的唯一屋面。该语义细分留给后续分层坡面工作。

[最终 manifest](samples/phase_02_4_3_a/manifest.json)：**27 个样本，47,081 个最终占用体素，
19,453 个实际屋顶 writer 体素**。其中传统 9 个变体为 11,093 / 5,977；
复合 18 个变体为 35,988 / 13,476。逐个对比旧 Phase B 导出的 geometryFingerprint，
**18 / 18 完全一致**，没有因本轮传统屋顶修复改变已冻结复合样本。

已独立解压全部 27 份 JSON.gz，检查唯一 XYZ、完整状态／实际归属子集、
输入／几何／renderer／Java 源码／fixture-resource-build 指纹，以及壳层数、
实际天井、长方形中心顶点和六角轮廓。故意过期的源码及 fixture 指纹均被拒绝。
导出器批次开始与结束都核对输入指纹，防止绘图期间发生输入变化；独立导出器测试 3 / 3。
日志：`tmp-roof-tr-integrity.log`、`tmp-roof-tr-export.log`。

导出时 HEAD：`67d79dca9c79b202e6a942a8b35e16cdcf69870b`；它只是版本定位，
包含工作区修改的实际验证版本以指纹为准：

- Java source SHA-256：`57f1087502e21bc27710c0d7c5c59f02596106c7c9951b22d62d454fdc75ba38`。
- Evidence input SHA-256：`e340f02716a51333c54e3d3e1c67eef8bec80a58fc979b4abe457354d25026a4`。

已查看 [TR03 完整建筑](samples/phase_02_4_3_a/TR03_xieshan_building.png)、
[TR05 六角完整建筑](samples/phase_02_4_3_a/TR05_hexagon_building.png)、
[TR05 转角断面](samples/phase_02_4_3_a/TR05_hexagon_corners.png) 和
[TR06 卷棚断面](samples/phase_02_4_3_a/TR06_juanpeng.png)。输出含 64 张数据驱动图像。
歇山仍为当前离散转换基线，没有独立山花及戗脊网络；不能仅凭有 XIESHAN 枚举就宣称
传统歇山造型已完整实现。

图像包含俯视高度图、两个主要方向完整断面、转角对角线及近檐断面、屋顶轴测及完整建筑占用图。
体素图把楼梯、半砖等画成占用立方体，不能替代 Minecraft 实际形状、贴图及真机质量验收。

## 历史契约与 Golden 更新说明

初次完整回归发现五个失败：两项旧专用屋顶用例传入 double_eave=true 却断言单层几何；
一条 clock-tower 回放被新增的多边形限制误拒；同一个楼阁摘要改变导致两个 Golden 断言失败。

- Mansard / Bellcast-HIP 用例的所有原始单层几何断言保留，并新增未支持重檐必须诊断的负例；
  不再通过静默忽略层数让用例成功。
- 撤销过度严格的 footprint 排斥，保留既有 MASKED 四面组合；未修改捕获的回放 JSON，
  未加入回放白名单或降低 >1000 patches 的整体建筑门槛。
- 四面攒尖的支撑填充沿用既有材质／坡度规则，避免引入强制实心填充默认值。
- east_asian_pavilion 的计划不变，明确 overhang=1 现在优先于 flying_eaves 提示扩张；
  新增对终态两片屋顶的实际边界断言。Golden 预览摘要由 `0bdaf93985520472` 更新为
  `17cfbfab7f06f7bc`，保留预览／应用一致性及原结构检查，其余五个样本摘要不变。

## Java full regression

最终 `build constraintParityTest --offline --console=plain`：BUILD SUCCESSFUL。
主测试 **4,186 项，0 failures / errors，6 skipped**；独立 userStylePackTest **4 / 4**。
全部 13 项 TraditionalRoofFoundationTest 及原有屋顶／回放／预览应用一致性检查均包含在内。
完整 JUnit：`build/test-results/test/`；日志：`tmp-roof-tr-final-full.log`。

环境为缓存 Gradle 9.1.0 + JDK 22，测试使用工作区 java.io.tmpdir。
Fabric Loom 的 Mercury remapSourcesJar 发出非致命 EmptyStackException 源码映射警告；
最终构建与检查已成功，未把该警告隐藏为“无警告”。


## Python full regression

最终完整运行：1,316 passed，1 skipped，1 warning（依赖库弃用提示）。
使用 backend venv 与工作区 pytest 临时目录。报告：`build/test-results/python/pytest.xml`；
日志：`tmp-python-tr-final-tests.log`。

## Constraint parity

constraintParityTest **200 / 200**；quality gate 的独立 parity 调用也通过。
`python_backend/tools/spec_contract_smoke.py`：PASS。


## Quality Gate and Golden

`python -m eval.ci_gate --quick` 六项全部 PASS：golden_scenarios、diversity_ci、
diversity_negative、assembly_repair_negative、constraint_parity、shape_fixtures。
quick 模式跳过的 unittest 子进程由上方完整 Python 回归覆盖；不是省略整个后端验证。
日志：`tmp-roof-tr-final-quality.log`。Java 六类样本的结构、预览／应用与 Golden 也通过。


## Architecture

当前 workflow 中 19 条架构脚本命令全部通过，包括分层、结构生成器冻结、活动文档、
死符号文档、死代码／接口／不可达类型、设计权威和生成入口及其自测。
日志：`tmp-roof-tr-final-architecture.log`；最终文档写入后另复核文档与面板行数门禁。

## Design authority and generation entrypoints

静态设计权威和生成入口检查通过。既有否定、未知词、用户覆盖、AI 值保持、显式遗漏与 preset opt-in
仍通过原有全量套件验证；本轮不修改关键词提取器或 building_contract。

## 仍冻结的能力与下一步

- 通用三屋面以上组合、任意角度求交、复杂非中心庭院仍冻结。
- 原生任意多边形多面攒尖、独立曲面层／重檐交接、多层厚度、平板向下填充的净空契约暂未实现；
  既有四面高度场的 MASKED 组合保留，不标成原生多面能力。
- StyleRoofGeometry 的缺省 style 推断及 hasRoofFeature 的 legacy substring 提示仍有偏置风险；
  本轮保证明确字段不被其覆盖，不宣称已完成所有历史推断退出。
- 专用剖面类型（卷棚、钟形等）使用各自内建剖面，通用 roof_slope_profile 不是所有类型的任意曲线 API；
  后续应逐类型收紧可组合参数契约。HIP 的长脊仍遵循矩形跨度，不宣称任意脊网或独立方向坡度。
- 现有 flying_eaves / dougong 主要是檐下带／装饰近似，不等同于举折、翼角上翘的真实曲面。
- 檐口实际 XYZ 外部碰撞已有门禁，但未绑定 region 的几何许可和独立合法悬挑域仍为既有限制；
  不在本轮重开檐口事务架构。
- 未运行 LLM provider 生成或 Minecraft 真机预览／确认／撤销；本代理未执行提交或推送。
  工作区指纹用于标识本次验证源码，不能把其他提交的远程 CI 当作工作区验证结果。

本轮完成基础审查、必要修复及基线后停止。下一阶段建议 Phase 02.4.3-B：
在现有生产路径内定义可审计的坡面剖面与翼角参数，保留用户／LLM 设计权威，再逐步扩展飞檐；
不同时扩展复杂体量、室内及立面系统。


## Baseline remote CI closure (verified 2026-12-04)

GitHub Actions [run 47134939153](https://github.com/Theopote/FormaCraft_Mod/actions/runs/47134939153)
was independently fetched through the GitHub connector for push commit
`b97bde0b5290a34539415024fa5b4363a2d81940`: architecture, java, python and quality
are all completed / success (4/4). This closes the baseline remote-CI uncertainty
above. It does not certify the later uncommitted A.1 workspace; see its separate
[delivery report](PHASE_02_4_3_A_1_DELIVERY_REPORT.md).
