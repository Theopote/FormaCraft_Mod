# FormaCraft 项目审查与验收记录

2026-12-16 · 基线 5d8550a9 · 初审 BLOCK

## 范围与方法

核对六份架构与治理文档、CI 入口、Python 规划服务和 Java 路由修复代码。按默认 LlmPlan 链路追踪请求、授权、补全及校验。BuildingSpec 仅属显式兼容路径。以下是按风险抽样的仓库审查，不代表每个类均经过人工审计。

| Finding | File:line | Rule/branch | Owner | Classification | User impact | Remedy | Test |
|---|---|---|---|---|---|---|---|
| P0 否定仍授权 | assembly_plan_validator.py:65、building_research_agent.py:410 | 黑名单漏掉 never use、don't use 等 | 玩家 | EXPLICIT_TEMPLATE 越界为 DESIGN_OVERRIDE | 被拒绝的模板仍可能进入方案 | 共用指令解析，否定和冲突时不授权 | 中英文否定、未知 ID、明确选择 |
| P1 残缺图被掩盖 | assembly_plan_validator.py:90、131、198 | 仅检查非空 components，注入后校验提前返回 | 玩家和模型 | DESIGN_OVERRIDE | 可能丢失连接，错误计划通过 | 已提供的连接或格式错误交给校验 | 比对原图与错误码 |
| P1 Java 判定偏宽，待验证 | LandmarkMisrouteRepair.java:69–73 | contains 匹配 ID 前缀及否定文本 | 玩家 | EXPLICIT_TEMPLATE | 有跳过诊断的风险，尚未证实会实际建造 | 分别测试误路由诊断与实际执行入口 | 同名前缀、否定、真实 module_id |
| P2 构建复现受阻 | .github/workflows/build.yml:109、build.gradle | Python 和 Fabric 插件依赖未齐 | 工程 | HARD_CONSTRAINT | 本机无法证明完整回归 | 保留锁定版本，在依赖齐备环境重跑 | pytest、Gradle test |

## 修复顺序

先收紧预设授权，再保留残缺图的诊断。后续用 Java 测试验证诊断条件，再对同一 BlockPatch 做选区、保护区、预览确认一致性及撤销回放。没有游戏实测证据前不判定这些模块通过。

## 第一轮验收 · WARN

### 已改与计划差异

1. 规划端 ai_planner.py:323 与 generation_capability.py:481 通过地标解析器取授权。assembly_plan_repair.py:147–150 用同一解析结果补全和校验。两类注册表仍各自核对 ID。新增的词项只识别显式指令和否定，不推断建筑或风格。未改变 prompt、设计来源、Java 编译或兼容路径。
2. 实测输入 never use preset:spiral_watchtower 加空 ASSEMBLY。原函数写入 assembly.preset 和空 presetParams。现在解析结果为空，补全提前返回。只有正向明确授权且未提供几何内容时允许补全。未知 ID 不做近似替换。
3. graph 仅含 connections 时，原逻辑可插入 preset 并提前结束校验。现在保留原图并返回 E_ASSEMBLY_EMPTY。错误类型的 params、assembly、graph、ops 不再被补全掩盖。沿用既有有限修复和 capability_gap，不新增错误协议。
4. DESIGN_DECISION_INVENTORY.md 追加授权和不完整输入两项记录。无删除，无新增建筑枚举、预设或设计默认值。

### 证据与限制

- 仓库根目录运行 python -X utf8 scripts/check_design_authority_invariants.py 和 git diff --check，均通过。Git 提示清单文件换行符转换。
- python_backend 下运行 python -X utf8 -m unittest tests.test_preset_authorization tests.test_assembly_plan_validator tests.test_design_authority_regressions tests.test_circulation_plan_normalizer，45 项全部通过。覆盖中英文否定、明确选择、未知名称、混合描述、模型图保留、错误输入和修复失败。首次回归发现“别墅”被误判，已修正并加入测试。
- 修改前启动 python -X utf8 -m unittest discover -s tests，903 项，37 错误、1 失败。其中 36 项缺 pytest、requests、httpx 或 fastapi，另有 architecture_researcher 属性错误和后端启动退出。后两项未独立定位。该轮与编辑时间有重叠，不能作为严格的前后对照。依赖安装因网络超时受阻。完整 pytest 未执行。
- Gradle Wrapper 默认缓存锁拒绝访问，隔离目录下载失败。改用本机 Gradle 9.9.4 和 JDK 25 离线执行 test，隔离缓存缺 fabric-loom 1.11.8，未进入编译。保留原有未提交的 wrapper 配置。
- 保守限制：同一分句中无关的否定也可能阻止授权。建议将独立条件用逗号分开。多条预设指令不自动选第一条。解析未覆盖所有语言或引用语境。Java 的前缀判断还受 looksMisrouted 条件限制，需要单独验证。
- 尚未运行真实模型、游戏客户端、专用服务器、预览与实际方块对照、撤销压力测试。发布前仍需执行完整 CI 和上述游戏验收。

## 第二轮验收 · 2026-12-16 · 基线 24c57c4c

**专项通过，整体 WARN。** 更正第一轮 P1 推测。原来两条返回分支分别判断“文字授权且无误路由”和“无误路由”，合并后仅与误路由有关。相似 ID 不能单独绕过该诊断。已删除重复的文字授权判断。该类不负责实际授权。

| Finding | File:line（修改前） | Rule/branch | Owner | Classification | User impact | Remedy | Test |
|---|---|---|---|---|---|---|---|
| 误拦截原创方案 | LandmarkMisrouteRepair.java:76–85 | ASSEMBLY、FBD 或 ID 含 ring 就可能报错 | 用户与模型 | NONBINDING_HINT 被过度使用 | 原创结构无法进入后续环节 | 在既有地标检测范围内只诊断 ASSEMBLY 的完整 office_ring ID | authoredCompositionsAreNotOfficeRings |
| 先前错误被覆盖 | LandmarkMisrouteRepair.java:21–37 | 已有 gap 仍再次写入 | Java | HARD_CONSTRAINT | 丢失首次失败原因 | 优先返回原计划 | earlierCapabilityGapHasPriority |

### 计划差异与验证

- 41 × 37 × 113 的 spring_lattice、legs、viewing_ring 在此诊断阶段原本可能被标成 E_LANDMARK_ROUTE_UNSUPPORTED，现在原对象返回。下游仍要校验几何。含 office_ring 的错配样本继续报原错误码并保留构件。已有 E_ORIGINAL 保持不变。
- 无新增建筑类型、风格词、预设、默认值或执行器。使用既有测试中的 office_ring 精确标识取代宽泛子串。清单增加 Landmark misroute diagnostics 一节。未改提示词、Python 规划、正式编译路由、BlockPatch 或兼容入口。
- 本地 JDK 25 用 javac -proc:none 编译修改类、测试夹具和 9 个测试类，通过 JUnit Platform Launcher 运行。使用已有 build/classes/java/main 及缓存依赖，排除 Fabric 启动监听器。旧实现 32 项通过，追加两项后 32 通过、2 失败。修复后再加入授权文字对照测试，扩大至 93 项全部通过。包含否定、陌生组合、显式预设、相似 ID、尺寸保留及原诊断优先。常规复验可运行 gradlew.bat test --tests "*Landmark*" --tests "*MisrouteRepairTest"。
- 同上轮四组 Python 专项 45 项通过，scripts/check_design_authority_invariants.py 通过。未执行 Gradle 全量构建、Fabric 集成、真实模型或游戏验证。
- 剩余局限：地标检测仍可能把否定语境中的名称作为线索，office_ring 也可能是有意设计。不同 ID 的错误组合可能漏报。后续宜用可信的结构化设计意图验证，不应扩大关键词表。

## 第三轮验收 · 2026-12-16 · 体量交接与门洞

**专项通过，整体 WARN。** 基于 24c57c4c 及上一轮工作区继续修改。范围为 MassJunctionRepair 调用的真实接触面通道算法。未更改旧 AABB 接口、屋顶设计、立面风格、层高和楼板厚度。

| Finding | File:line（修复后） | Rule/branch | Owner | Classification | User impact | Remedy | Test |
|---|---|---|---|---|---|---|---|
| P1 偶数宽门洞偏移 | MassJunctionGeometry.java:322 | 原先绝对坐标中点向零取整再减半宽 | 用户和模型定宽，Java 定坐标 | GEOMETRY | 门洞与接触面等宽仍可能失败 | 以剩余格数居中 | centeredForAllFacesWidthsAndTranslations |
| P1 残缺区域挡住完整区域 | 同文件:154 | 原先先按包围范围选最大区域 | Java | GEOMETRY | 有完整入口仍报错 | 保留最宽的完整居中候选 | completeRegionBeatsLargerBrokenContact |
| P1 越界通道部分成功 | 同文件:160 | 打包时丢弃越界格 | Java | HARD_CONSTRAINT | 通道未贯穿墙体 | 预检两端和楼板坐标 | unrepresentableWallThicknessCannotProducePartialSuccess |
| P2 楼板重复计算 | 同文件:203 | 每层重复向集合写入 | Java | GEOMETRY | 增加计算量 | 每列只处理一次并保持顺序 | thickWallsKeepOrderedFloorAndUnchangedClearHeight |

### 方案前后与边界

- 输入方案原样保留。朝东接触面 Z 为 10、11，门宽 2、高 3，原起点 9 越出接触面，修复后使用 10、11。两墙厚度分别为 1、2 时共开挖 18 格，楼板连接 6 格。奇数余量留在坐标较大侧。
- 不在同一破损区域偏移寻找旁路。不同连通区域按原有宽度优先顺序尝试，等宽沿用输入顺序。无完整候选仍返回 insufficientContact，上游沿用 E_JUNCTION_OPENING_INSUFFICIENT_CONTACT。未添加关键词、枚举、预设或美学默认值。设计清单新增 Contact aperture coordinates，未删除条目。
- 对 2+2 厚墙、3 格高门洞，原每列尝试加入 15 次楼板坐标，现为 4 次，最终仍为 4 格。这是循环次数推导，未测游戏帧率。

### 验证与剩余风险

- 旧实现运行第一批 97 项，新增测试中 3 项失败。修改后 JDK 25 本地 javac 和 JUnit Platform 共 118 项通过，0 跳过。包含四向、三种平移、1–9 格跨度及全部可用宽度共 540 组，另含破洞、净高不足、越界及两侧厚墙。上轮地标正反例、陌生组合与显式预设同时通过。本轮不改规划语言。
- 复验可运行 gradlew.bat test --tests "*JunctionApertureGeometryTest" --tests "*MisrouteRepairTest" --tests "*Landmark*" --tests "*RoofPitchGeometryTest" --tests "*ResolvedFloorLayoutTest" --tests "*FacadeDesignValidatorTest" --tests "*FloorLayoutOverflowRepairTest"。实际通过本地缓存和 build/audit-geometry.ps1 临时脚本执行，使用 src/test/resources，非全量干净构建。设计权限检查通过。未验证游戏内最终放置、预览或撤销。
- 独立待办：AssemblyFacadeOps.java:274–276、585–599 的矩形开口循环使用含两端的半宽，偶数宽可能多写一列。默认内框还可能占用净开口。需要核对 doorW、winW 与边框的尺寸契约，补充实际方块写入测试。该路径和本轮体量之间的连接门洞不同。屋顶坡度、楼层布局及立面校验仅做专项回归，不能据此判断完整建筑的视觉质量。

## 第四轮验收 · 2026-12-16 · 立面与开口

**专项通过，整体 WARN。** 验收时 HEAD 为 4bfce2c8。审查链路为 LlmPlan 的 ASSEMBLY 构件 → AssemblyComponentEmitter → MetaAssemblyEngine 的 OPENINGS → AssemblyFacadeOps → AssemblyPatchGenerator。未修改兼容入口、预设选择或模型提示词。

| Finding | File:line | Rule/branch | Owner | Classification | User impact | Remedy | Test |
|---|---|---|---|---|---|---|---|
| P1 门宽高丢失 | AssemblyComponentEmitter.java:608 | 原先只传通用窗宽高 | 玩家和模型 | GEOMETRY | 指定 4×5 可能执行为 2×3 | 保留 doorW、doorH 和显式零值 | authoredDoorSurvivesCompilation |
| P1 开口位于中心面 | AssemblyFacadeOps.java:598 | 以前法向取中点，偶数盒体上界也多一格 | Java | GEOMETRY | 外墙未打通或室内出现窗户 | 对齐固定截面封闭盒体的四个边界 | evenShellHasExactlyItsAuthoredBounds、四向坐标测试 |
| P1 门框占净空 | AssemblyFacadeOps.java:625 | 边框占用最下排和侧边 | 玩家定净尺寸，Java 执行 | GEOMETRY | 无法通行 | 侧框和过梁置于净空外，限于墙面 | 252 组门洞 |
| P1 偶数矩形窗多一列 | AssemblyFacadeOps.java:637 | 正负半宽两端均包含 | Java | GEOMETRY | 多写一列或窄窗全被框遮住 | 按起点与精确列数写入，保留玻璃 | 负坐标、相邻窗、零框测试 |
| P1 无法执行时丢失开口 | AssemblyPatchGenerator.java:188 | 尺寸超限或窗棂完全遮挡 | Java | HARD_CONSTRAINT | 建筑仍可能被当作成功 | E_ASSEMBLY_OPENING_CONFLICT，终止该构件生成 | requireFit 与窗棂冲突单测，捕获链路经编译和静态检查 |

### 前后差异与取舍

- 16×12 外墙平面从 X=[-8,8]、Z=[-6,6] 改为 X=[-8,7]、Z=[-6,5]。南面门原可能写入 Z=0，现写入 Z=5。模型输入不变，保留显式高度、门宽、框材和禁用边框指令。
- 本轮采用门宽高表示净空的约定。箱体门缺少 sillY 时采用 TECHNICAL_DEFAULT 1，位于底板上方。显式 0 仍执行。矩形窗保留内框，若内框会完全遮挡玻璃，多余框厚仅占可用窗间距，空间不足时外框可能不完整。无新增建筑类别、风格规则、预设或路由启发式。设计清单追加 ASSEMBLY facade apertures，无删除。
- 旧代码上新增两个编译测试均失败。修改后通过本地 JDK 25、缓存依赖和 JUnit Platform 运行 126 项，零跳过。测试覆盖 4 个朝向 × 7 种宽度 × 9 种高度的门洞，36 组无框矩形窗，显式零值、空开口列表、窗棂冲突及既有否定、陌生组合与预设用例。常规复验入口为 gradlew.bat test --tests "*FacadeOpeningGeometryTest"。本次实际使用 build/audit-facade.ps1 临时脚本编译三个改动类和专项测试。
- 验证到编译参数及方块坐标、材质角色回调，未启动 Fabric、真实模型或进行存档内放置及撤销。扭转、变截面墙体仍需按楼层截面单独处理。拱窗与玫瑰窗仅调整所在墙面，未验证曲线离散宽度。原有窗阵列自动缩减行列规则尚未改造，不能将单窗尺寸校验视为完整立面保真验收。

## 第五轮验收 · 2026-12-16 · 窗阵列与屋顶坡度

基线 1a8df291。专项通过，整体 WARN。此次修改集中在参数传递和几何可执行性，未改变风格、建筑分类或预设路由。

| 风险 | 位置 | 旧行为 | 本轮处理 |
|---|---|---|---|
| P1 窗阵列失真 | AssemblyComponentEmitter.java:611，AssemblyFacadeOps.java:309、572 | 编译时填满默认字段，执行时可能少做一排窗或移动窗台 | 保留省略状态。明确指定的数量、间距、最小边距和窗台标高不再自动改写。冲突进入 E_ASSEMBLY_OPENING_CONFLICT |
| P1 无法识别的屋顶沿用双坡计算 | RoofPitchGeometry.java:53 | none、空串或未知类型可能取得双坡顶的计算高度 | 参数入口有明确屋顶字段且设有坡度时拒绝无效组合。未提供类型时保留已有计算约定 |
| P1 数值坡高可算但不能落地 | RoofPitchGeometry.java:80 | 两格宽双坡顶也可能得到正坡高 | 坡度计算后复用尺寸与预算校验，按出檐后的实际跨度判断 |
| P2 测试顺序依赖 | LandmarkMisrouteRepairTest、SiheyuanCourtyardMisrouteRepairTest | 线程上残留的错误使烟囱与老虎窗对齐提前退出 | 两组测试各自在用例后清理诊断，不改变生产错误处理 |

### 参数与取舍

- 16 格墙面指定 4 列，每窗 3 格、两边各留至少 1 格。原先默认间距 2 会使列数缩为 3。现在优先满足 4 列，未指定的等间距取 0，两边各余 2 格。若明确要求间距 2，所需宽度为 20 格，系统报告冲突。省略行列时仍可自动减少，原有偏好为两行三列。窗台缺省时从墙面下界加可用边距起算。此约定可能让部分自动间距变小。
- 2×15 双坡屋顶指定 45°，无出檐时拒绝；每边出檐 1 格后可形成两层高的屋面。13×19 歇山顶旋转 90° 并同步旋转屋脊后，45°、出檐 1 格均计算为 8 层。另检验了四坡攒尖屋面不同方向坡长不一致时的单坡度限制。
- 新增测试旧实现失败 3 项，修复后专项扩展至 201 项。地标与屋顶附件组合单独复现 3 项失败，四合院与附件组合也复现 3 项失败。清理状态后，同一组 201 项 JUnit 测试按测试类正序、逆序各通过一次，未跳过。包含 288 组窗阵列刚好放下与少一格的对照、屋面空间关系、平屋顶覆盖、屋面接缝、烟囱和老虎窗对齐。
- 通过本地 JDK 25、缓存依赖与临时 build/audit-layout.ps1 执行。可用 Gradle 的 test 任务按 RoofPitchGeometryTest、FacadeOpeningGeometryTest、RoofHostedChimneyAlignmentTest、RoofHostedDormerAlignmentTest 等类复验。未完成 Gradle 全量构建、真实模型与游戏内验收。空间关系和接缝测试不能证明所有复杂屋顶均无缝。扭转及变截面立面、偶数宽拱窗仍未修改。

## 第六轮验收 · 2026-12-16 · 收分、扭转立面与拱窗

**专项通过，整体 WARN。** 基于 1a8df291 及第五轮工作区修改继续。此次处理由 SHELL_BOX / BOX_SHELL 编译出的封闭墙体立面。保留玩家和模型指定的尺寸、朝向、窗阵列、内凹深度和材料。Java 只处理几何映射与越界诊断。

| 风险 | 位置 | 修改与验证 |
|---|---|---|
| P1 上层开口脱离收分墙面 | AssemblyComponentEmitter.java:546、ShellOpeningFrame.java | 把所属盒体的截面信息传给编译后的开口与表面图案。各盒体独立，普通直墙沿用原路径 |
| P1 旋转后门洞残留斜向墙格 | AssemblyShellOps.java:148、ShellOpeningFrame.project | 与外墙共用旋转和向内补格。仅连接同层、同内凹深度、相邻的采样列 |
| P1 表面图案仍留在底层轮廓 | AssemblyFacadeOps.java:92、353 | SURFACE_PATTERN 按每层实际宽度采样，再投影到外墙 |
| P1 偶数拱窗多一列，单格边框未识别边缘 | AssemblyFacadeOps.java:686、723 | 按指定列数扫描，以半格为对称轴，边框从距离 1 的邻格开始检查。偶数拱顶用居中两格表达拱心石 |

### 前后对照

- 16×12、高 10 的盒体，顶部比例 0.5。原南面开口始终在 Z=5。修复后顶部跟随外墙到 Z=2，向内凹一格的装饰在 Z=1。开口不再适合当前截面时，沿用 E_ASSEMBLY_OPENING_CONFLICT，保留原尺寸供重新规划。
- 4 格宽拱窗的横向采样从 5 列改为 4 列。内框厚度按可用宽高限制，极窄拱窗可能无法显示完整边框。未新增建筑分类、预设或公开参数。设计清单新增对应记录。

### 验证和局限

- 本地 JDK 25、已有缓存及 build/audit-shell.ps1 临时编译脚本。208 项 JUnit 专项测试按测试类正序及逆序各通过一次，无跳过。新增 ShellOpeningFrameTest 共 7 项。常规复验可用 gradlew.bat test --tests "*ShellOpeningFrameTest" --tests "*FacadeOpeningGeometryTest"。
- 264 条采样行来自 3 种旋转量、2 种底宽、4 个朝向和 11 个高度。对照墙体坐标和补格序列，另以手算坐标验证收分及旋转。216 组圆拱和尖拱覆盖宽 1–9、高 1–12，检查范围、镜像和边框。数量是测试内部组合。设计权限检查通过。
- 未执行完整 Gradle 构建、Fabric 实机放置或撤销。坐标回调不等于最终方块材质与实际通行验收。整数旋转可能使多个采样点落在同一格。无所属盒体的直接 OPENINGS、独立 FACADE_GRID、柱廊与异形曲面未扩展。本轮未修改复合屋顶交接算法。

## 第七轮验收 · 2026-12-16 · 复合屋顶交线与高低屋面

**专项通过，整体 WARN。** 基线 1a8df291，包含前两轮尚未提交的工作区修改。检查链路为 RoofSurfaceQuery → RoofSurfaceIntersection → RoofIntersectionCurves → RoofCompositionVoxels。另检查 RoofSpatialRelation 和 RoofHighLowRelation。未改屋顶造型、坡度、材料、用户授权范围或预设，未添加新默认值。

| 风险 | 代码位置 | 复现与修复 |
|---|---|---|
| P1 接缝偏移半格 | RoofIntersectionCurves.java:117 | 原交叉点从格角插值，离散点按格心采样。统一为格心后，交点与输出方块列一致 |
| P1 分离区域误判接触 | RoofSurfaceIntersection.java:255 | 不同区域分别高出和低于另一屋面，没有交点或邻接证据时保持垂直分离 |
| P1 多层方块漏判接触 | RoofSurfaceIntersection.java:168 | 两侧都有实际占用数据时，检查真实高度集合中的相同及相邻高度，优先报告同格相交 |
| P2 合法边缘坐标抛出越界异常 | RoofSurfaceIntersection.java:368、RoofIntersectionCurves.orderByAdjacency、RoofHighLowRelation.java:310 | 坡面探测、接缝遍历和屋檐边界不再打包超出范围的邻格，不扩大可建造区域 |
| P2 多段交线重复扫描 | RoofIntersectionCurves.java:86 | 交叉边按起点建立索引，避免每个连通区域重新扫描全部交叉边。离散曲线从稳定端点遍历。未做帧率或耗时基准 |

### 修复证据

- X 为 -39 和 -38 的相邻列上，两屋面高度分别为 14→10 和 8→12。交点位于两格心连线的 75% 处。原 X=-38.25 落入 -39 列，修复后 X=-37.75 落入 -38 列。连续交点高度 11，按原有上包络规则输出 Y=12。覆盖两个轴向、镜像和四种平移，共 16 组，并断言 BlockPatch 坐标。
- 两屋面同列占用高度分别为 {2,10} 和 {3,6} 时，2 与 3 相邻。高度换成 {4,7} 时分离，换成 {3,10} 时优先报告交叠。同一测试包含交换两侧的验证。
- 先后两批新增测试各复现 2 个旧实现失败。修复后用本机 JDK 25、缓存类与依赖、build/audit-joins.ps1 运行 215 项 JUnit 专项测试，正序、逆序各通过一次，无跳过。新增 RoofJoinSamplingTest 共 7 项，含 128 个分离交段的落块核对、L/T/十字形分支覆盖和正负坐标极值。可用 gradlew.bat test --tests "*RoofJoinSamplingTest" --tests "*RoofSpatialRelation02421Test" --tests "*RoofSeamAuditTest" 做针对性复验。
- 已运行设计权限检查。未完成干净 Gradle 构建、Fabric 游戏内建造、预览与撤销。分支测试检查采样顺序和覆盖范围，不能证明所有多坡建筑均无裂缝或悬空。仅一侧有真实占用数据时仍沿用区间近似。传统重檐、翼角和装饰构件本轮未修改。

## 第八轮验收 · 2026-12-17 · 中国传统建筑屋面与木构专项

本轮检查原生抬梁式大殿生成路径，暂停场地感知开发。保留模型指定的屋面类型、材质、出檐、曲率、柱网与构件开关。未新增建筑风格模板，未改写其他建筑的设计指令。

### 复现与修正

首批测试在旧实现上复现 3 项失败，原 89 项通过。新实现把下述规则落实到最终方块坐标及方块朝向。

| 位置 | 复现问题 | 修改与验证 |
|---|---|---|
| ChineseHallRoofGenerator.hall / TailiangTimberHallBuilder | 悬山、歇山山面落在入口上方，正脊垂直于面阔 | 将采样器的坡长轴映射到殿堂进深，同步旋转楼梯方块状态。按进深计算两坡默认坡长。25×15 大殿在四个入口方向逐格检查侧山墙、正脊、前后坡和悬山出挑 |
| 重檐上下层 | 两个完整屋面叠放，内部残留下层脊，正脊比指定升高多 1 格 | 下层改成四坡环形檐，中心留空。按上下层水平坡长分配正脊总升高，沿上层边框逐列接至实际屋面底部，反馈内收和檐口高差。验证升高 3、6、11 格 |
| 翼角、曲线、出檐 | 重檐悬山或零出檐会被默认翘角触发不支持组合。歇山山面位置随出檐漂移 | 仅对有出檐的庑殿与歇山默认起翘，显式不支持的组合仍报错。歇山山面通常内收 2 格，短坡受可用坡长约束。保留曲率、翼角以及显式材质控制 |
| 正脊、垂脊、戗脊 | 楼梯半格和纯对角接触可能使交点不完整 | 采用完整瓦块形成脊线和转接格，歇山转角与垂脊共用肩部接点。按出檐 0–3 格、三种屋面和四角检查。未额外添加鸱吻、脊兽或其他装饰 |
| 柱网、梁架与斗拱 | 横梁方向与更正后的屋脊不匹配，上层梁缺少接至屋底的支承 | 横梁沿进深、檩枋沿面阔，在柱网处布置短柱并止于屋面或承托圈下。单开间保留端架，不增加室内柱。浅进深四层梁架避免退距取整至零。沿用斗拱逐列限高与构件开关 |

旧测试中两处断言固定了原山面和梁架方向，已按正门、面阔、进深的关系更新，仍逐格检查四向旋转、净空、山墙封闭、梁端连接和构件材质。主要回归文件为 ChineseHallSpaceTest.java、ChineseRoofFormsTest.java。

### 验收范围

- 本机 JDK 25、缓存依赖和 Fabric 测试环境。传统建筑及屋脊专项 97 项、复合屋顶与接缝回归 215 项全部通过，均无跳过。Python 中国建筑参数、材质与共享验收用例 10 项通过。设计权限检查和 Git 差异检查通过。
- 本轮验证方块几何和支承接触。斗拱为方块近似，未校核历史营造尺度或结构承载力。庑殿沿短向收坡，方形或进深大于面阔的特殊比例仍需单独审看。极浅重檐的下层起翘受到可用檐高限制，正脊升高与局部翼角高度需分别理解。
- 待实机对照：同场建造 25×15 的单檐悬山、单檐歇山、重檐歇山及重檐庑殿，切换南向和东向。检查正立面脊线、两侧山花、翼角曲线、檐间透空、斗拱与瓦面交接。再检查预览、确认、撤销。未做完整 Gradle 构建或游戏内验收，未提交 Git。

## 第九轮 · 中国传统建筑翼角与檐下支承（2026-12-17）

修改前新增的四项回归均失败，原有中式专项 97 项通过。修改后四项全部通过。

| 检查位置 | 处理结果 |
| --- | --- |
| 庑殿、歇山翼角 | 固定三格范围改为出檐加两格，受两个方向半跨限制。双向平滑衰减，整格取整。测试出檐与起翘均为三格时，沿檐从角点向内的相对高度依次为 3、3、2、1、0、0，正脊不变。 |
| 抬梁厅堂补间 | 无副阶时，柱轴距至少四格且有出檐的开间在梁枋高度设置补间，奇数轴距取中间相邻两格。四向验证五格高厅堂的入口净空。副阶存在时，新增支臂止于外柱圈之前。 |
| 柱头及转角 | 顺出檐延长柱头承托，庑殿与歇山四角以相邻方块连接斜向支臂，各列止于檐底下方。关闭斗拱时不添加。 |
| 省略屋顶 | 同时停用副阶虚拟檐底与斗拱，保留柱梁。 |

验证通过中式 Java 专项 101 项、构件衔接 215 项、Python 契约与验收 10 项，以及设计自主权检查和 git diff --check。使用本地编译与测试入口，未做完整 Gradle 构建或游戏内验收。

本轮采用方块尺度的简化支承，未按特定朝代复原铺作。游戏内建议对照 25×15、面阔三间的庑殿与歇山，将出檐从一格调到三格，重点看斜下方角部是否过厚、奇数轴距双格补间是否过密，再对照重檐下层与副阶外柱圈。

## 第十轮 · 抬梁厅堂立面与入口台基（2026-12-17）

原实现的踏步固定三排，逐排缩成七、五、三格，未填实下方，高台基无法接地。门楣投影受窗户开关控制，五格堂高的窗头半砖覆盖通长檐枋。修改前两项新增测试均失败，原有 101 项通过。

- 踏步按实际门洞左右边界等宽生成，随建筑旋转，副阶从外柱圈外侧起步。平台面占据本地高度 H，故踏步设 H+1 排，最外一排落在本地零层。下方用基础材质填实。按基础方块名匹配楼梯，例如安山岩、石英块和石砖，缺少匹配时采用石砖楼梯。关闭入口或踏步不生成垫块。
- 立面细部开启时，门楣随入口控制。窗头与通长檐枋同高时由檐枋兼作过梁，保留门洞三格净空。
- 复查柱网仍采用等分取整，偶数开间沿用现有入口所在开间。山面仍由山墙与瓦面边缘收口。本轮未调整明次梢间比例，未新增独立博风板或栏杆。
- 新增三项测试覆盖四向、台基一至四格、带副阶的偶数宽门洞、材料与开关。中式 Java 104 项、构件衔接 215 项、Python 10 项通过，设计自主权与 git diff --check 通过。
- 未修改地形逻辑。四格台基踏步向外占五排，比原来多两排，需在游戏中核对场地边界及坡地接地情况。尚未运行完整 Gradle 构建或游戏内验收。

## 第十一轮 · 面阔分间、副阶栏杆与山面收边（2026-12-17）

抬梁厅堂新增三个可选参数，已写入构造类型定义。默认保持等分柱网，不添加栏杆及山面饰条。

| 参数 | 用法与约束 |
| --- | --- |
| baySpansX | 从局部 X 起点按顺序填写逗号分隔的柱轴距。间数须与 baysX 一致，每间至少 3 格，合计为实际宽度减一。不满足时提示错误。宽 25 格、五间的示例为 3,5,8,5,3，主柱轴为 0、3、8、16、21、24。门窗、梁架、补间与入口踏步共用主柱网，副阶外柱另按原间距布置并避开门洞。 |
| includePorchRailings | 开启后在副阶外柱之间放置深色橡木栅栏，门洞两端以柱材收头。关闭入口则栏杆连续。无副阶及采用独立重檐时不新增栏杆。 |
| includeGableTrim | 在悬山、歇山山墙紧贴瓦底的最上一格使用 trim_block。保留瓦面与脊线。此为贴墙收边，尚未独立塑造悬挑博风板。 |

新增三项测试在修改前均失败，修改后中式 Java 107 项、构件衔接 215 项、Python 10 项通过。另通过类型定义 JSON 解析、设计自主权检查及 git diff --check。四向验证门洞及栏杆，检查违规分间和三种屋面开关差异。未跑完整 Gradle 构建，未在游戏内验证栅栏连接刷新、重檐上层收边及自然语言选参。

## 第十二轮 · 博风板、重檐识别与中文指令（2026-12-17）

- 新增 includeBargeboards，默认关闭。悬山沿挑出的最外侧瓦底生成，至少需要一格出檐。歇山在山墙外一格生成，下缘避开下方坡面。重檐按上层屋顶退距定位。沿用 trim_block，独立于贴墙的 includeGableTrim。
- 初版把博风板计入屋底，改变了部分斗拱的支承标高。现分开采样，在梁架、斗拱、屋面完成后按占用情况补入空位。四种组合均逐格对比开关结果，检查左右对称和原有非空气方块不变。
- 修复直接传入重檐歇山或 double_eave_xie_shan 时前缀过早剥离的问题，两个参数别名均与显式重檐标记生成结果一致。
- 单栋抬梁厅堂可用“悬山顶，面阔柱距3、5、8、5、3格，设置副阶栏杆，增加博风板，不要山面收边”。柱距推导宽度和间数。明确的冲突、超范围、组合不兼容及目标不明会报告，避免仅应用部分参数。仅覆盖已实现的中文表达，不代表任意自然语言均能识别。
- 中式 Java 109 项、构件衔接 215 项、Python 13 项通过。另通过类型定义 JSON 解析、设计自主权及 git diff --check。尚未做完整 Gradle 构建、联机指令到游戏落块的端到端验收。本轮未增加独立椽子、飞椽或脊端饰件。

## 第十三轮 · 檐下椽木、飞椽与正脊端饰（2026-12-17）

抬梁厅堂新增三个默认关闭的细部开关，示例为“重檐庑殿顶，出檐3格，设置椽子、飞椽和正脊端饰”。中文规则支持列举和分别取消。零出檐与明确要求生成椽木或飞椽冲突时，报告问题并保留原方案。

| 参数 | 方块生成方式 |
| --- | --- |
| includeRafters | 从各坡面中轴向两侧隔两格排布，按瓦底逐格取高，顺坡向使用柱材，无法设置轴向时用檐枋材。重檐上下层独立取样，翼角斜向区域留给已有角部构件。 |
| includeFlyingRafters | 最外排采用与檐枋对应的上半砖，无法匹配时用檐枋原材。与椽木同时开启时仅改变最外一排。 |
| includeRidgeCaps | 根据屋面坡长和歇山收进位置定位正脊端点。重檐只处理上层，正脊两端各加一块屋面半砖或指定的屋面材料，最高占用增加一格。正脊收成一点时跳过。 |

只填有瓦面支承的空位，避让已有梁架、斗拱和博风板。一格出檐可能没有空位，建议以三格出檐检查。生成说明记录椽木及飞椽合计新增方块数、候选数与端饰新增数。采用方块化简化表达，未复原完整的斜椽、鸱吻或脊兽。本轮沿用垂脊、戗脊原有转接方式。

验证通过中式 Java 113 项、构件衔接 215 项、Python 15 项，共 343 项。另通过类型定义 JSON 解析、设计自主权及 git diff --check。覆盖四向、重檐分层、四种屋顶脊端、无屋顶、零出檐及方形庑殿。未运行完整 Gradle 构建或游戏内视觉验收。

## 第十四轮 · 厅堂尺寸一致性与整体验收（2026-12-17）

生成前的尺寸预估没有处理小尺寸多开间的扩宽，也未扣除重檐不使用的副阶。原来请求宽 15、深 11、面阔九间、进深五间时，预估主体为 15×11，实际为 29×17。重檐在默认副阶参数下，预估的宽与深各多出 6 格。

现由同一方法确定预估及实际台基尺寸。保持各间至少三格柱距，主体长宽取奇数。保留设计指定的开间数，明确指定的宽深满足最低要求时不再附加偏好柱距。重檐不计副阶。未修改地形采样与落地算法，台基尺寸本身不含挑檐和外伸踏步。

三项新增测试在修复前全部失败，修复后中式 Java 116 项、构件衔接 215 项、Python 15 项通过。设计自主权、类型 JSON 解析、git diff --check 通过。新增组合测试使用三组请求尺寸及开间数、四个朝向、单双檐，共 24 组，逐格检查台基及入口三格净空。

### 游戏内验收建议

| 试建方案 | 检查位置 |
| --- | --- |
| 宽 15、深 11、九间×五间，副阶深 3 | 主体应为 29×17，单檐外台基 35×23，改为重檐后台基 29×17。切换正门朝向，比较预览与实际边界。 |
| 宽 25、深 15、五间×三间，面阔柱距 3、5、8、5、3 | 对齐门洞、台阶与副阶栏杆，检验七格净宽。出檐三格时检查博风板与椽头有无重叠。 |
| 宽 35、深 25、九间×五间，重檐庑殿 | 从正面及斜下方查看上下檐透空和翼角承托。核对四格高台基外伸五排踏步及撤销后的场地。 |

### 完整构建结果

Gradle 9.9.4 离线 build 成功，耗时 7 分 12 秒，14 个任务全部执行。使用项目内独立 Gradle 缓存与隔离临时输出目录，未改项目构建配置。通过 18 组装配评估、43 份装配示例、63 份文化卡及 39 个生成器注册键检查。专项测试数与 Gradle 测试存在重合，不重复累计。Gradle 临时测试明细随进程结束清理，构建日志保留于 build/audit14-full.log。

运行包 build/libs/formacraft-1.0.0.jar 已通过 ZIP 完整性、关键类与参数定义核对。源码包重映射出现 EmptyStackException，不能确认源码包映射完整。另有 Gradle 10 兼容性弃用警告。尚未启动游戏验证或提交 Git。
