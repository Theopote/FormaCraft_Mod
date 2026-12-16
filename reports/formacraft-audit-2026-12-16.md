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
