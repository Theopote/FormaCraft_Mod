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
