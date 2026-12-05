# Phase 02.4.3-B.1 — Generic Roof Profile & Segmented Juzhe Geometry

日期：2026-12-05。基准：`e31284c2d2bb5220eadf546528cdd9d966154fa0`。
本阶段在既有生产链实现数学剖面与分段举折，止于 B.1。没有新增文化模板、建筑类型、关键词路由、
平行计划/预览/证据系统，没有修改原始捕获计划、Golden 或 Quality Gate 阈值。
本报告的当前结果是本地工作区验证；基准提交号不代表这些未提交变更已经通过远程 CI。

## Task A / B — 参数与连续数学契约

源码：`common/generation/component/util/RoofProfile.java:6`，
`RoofGeometryContract.java:246`，`common/generation/design/DesignParameterRegistry.java`。
`RoofProfile` 是从现有 params 派生的不可变数学执行器，不是另一个建筑计划。

- `roof_slope_profile=linear`：f(t)=t。
- `roof_slope_profile=power`：f(t)=t^p；`roof_profile_exponent` 必须为明确的有限 JSON 数值，0<p≤32。
- `roof_slope_profile=piecewise_linear`：`roof_profile_knots` 为 2..64 个 [progress, normalizedHeight] 数值对，
  每段 f(t)=h_i+(h_(i+1)−h_i)(t−t_i)/(t_(i+1)−t_i)。起点严格 (0,0)、终点严格 (1,1)，
  progress 严格递增，height 在 [0,1] 且不减。
- 零斜率分段合法。null、数值字符串、Boolean、非有限值、重复/逆序 progress、下降高度、缺端点、
  超预算控制点均拒绝；不补点、不平滑、不重排、不改变明确折点。
- `evaluate(t)` 的有效域为有限 [0,1]；端点精确返回 0/1，结点列表防御复制且不可修改。
  指数上限/控制点数量是技术预算 HARD_CONSTRAINT，不是文化或审美规则。
- 新字段使用相同名称贯通 Java、Python ComponentModel、开放计划 JSON Schema、LLM prompt、
  normalization 和 DesignProvenance 注册表。camelCase 别名按既有来源优先级统一解析。
  控制字段必须配套其模式，互相矛盾的模式/控制字段返回冲突；不自动推导模式或填入指数。

历史 linear、curved、thai、gothic 的指数分别仍为 1、1.7、2.1、0.72；历史文化缺省分支不扩大。
新 profile、exponent、knots 完全由结构化设计决定。没有新增技术默认剖面，也未伪造用户来源。

Python：`app/models/roof_profile.py`；`app/models/llm_plan.py` 的模型验证；
`app/models/llm_plan_json_schema.py` 的开放 params properties；
`app/services/llm_plan_normalization.py:1165` 与 `llm_plan_system_prompt.py:15`。
保留原始数值和数组；只为原来未标记的模型输入记录 AI_PLANNED，不覆盖已有来源。
现存 strict structured-output schema 的 params 仍是封闭空对象，不能宣称该旧模式可表达这些参数；
本轮支持的是既有开放 params / json_object 路径及模型校验。未借 B.1 重构整个 strict schema。

## Task C / D — 实际生成器消费

入口：`RoofGenerator.java:40` → `StyleRoofGeometry.openProfile` → 既有原生屋顶路径。
一次执行解析不可变 profile，以作用域缓存复用，异常和嵌套调用均恢复之前状态。
`sampleRoofProfile` 复用相同函数并缓存其采样数组；没有逐 voxel 解析控制点 JSON。

| 屋面 | 实际消费与边界 |
|---|---|
| GABLE / YINGSHAN / XUANSHAN | 既有双坡行程采样；硬山端裁、悬挑、明确方向保持 |
| HIP / L-shaped HIP | 既有四坡及 L 形局部行程采样；新剖面不改 L 形拓扑 |
| XIESHAN | 主坡与端坡分别沿既有行程消费同一函数；交接规则保持 |
| PYRAMID | 各面归一化行程消费函数；ApexGeometry 只读、量化平台不等于设计顶点 |
| CROSS_GABLE | 恢复已有两组 sampleRoofProfile 的非线性能力；主次高度分别保持 |
| 已有庭院矩形环面 | 局部外檐/内檐行程消费函数，OPEN_TO_SKY 仍按最终占用保护 |
| JUANPENG / SALTBOX / BELLCAST / SHED 等 | 保留原生曲线；明确叠加新剖面返回能力诊断，不强制变形 |

合约能力矩阵扩为 26 种 × 12 参数；新控制字段在上述可执行基本类型中为 CONDITIONAL，
要求配套模式及原生支持域。逐面标量坡度、独立多层屋面等旧限制保持。

CROSS_GABLE 根因：原本已有采样执行器，validateParameters 的 nativeProfile 列表遗漏该类型。
修复依据是完整生产回归，而非只增加枚举：18/19 × 17、X/Z 脊向、主高 8、次高 5/8，
linear/curved/gothic/power/piecewise/含平台分段；检查最高点、独立次脊高度、镜像高度场、
六邻接连通、平移后精确 BlockState 一致性。没有新增十字屋顶拓扑或替换谷线算法。

## Task E — 高度求解顺序与设计保真

`ComponentSatelliteInference.makeRoofComponent` 原来先按缺省 GABLE 求高，再解析最终类型。
生产工厂回归使用宿主继承 pitch=45、9×13、overhang=0，并由现有结构化屋顶要求解析出 SHED：
旧顺序高度 5，完整行程 8 对应的正确 occupied height 是 9。
现在先解析有效类型/层数/悬挑，再求共享行程和高度；缺少悬挑的明确坡度沿用生成器的 0 格规则。
保留既有类型解析规则，未增加风格/语言判断。通过工厂维度断言和实际计划编译验证。
最终补充交叉来源回归另复现：`roof_type=flat(TECHNICAL_DEFAULT)` 与
`roofType=shed(USER_EXPLICIT)` 并存时，虽然 params 已选中 shed，归一前的局部 roofType
仍把 Dimensions 收尾成 1 层。现在从有效 params 刷新同一局部执行类型，使悬挑、台阶归一及
平顶收尾全部消费获胜值；不另建类型权威、不修改用户字段，也未修改旧测试断言。
退台域仍由原有 ResolvedFacadeLayers 先解析；新增 21×27×13 的明确退台宿主回归，
要求推导屋面确实缩到顶部域，并核对实际生成屋顶的峰值，不能仅以主体编译成功充当证据。
该用例与路由兼容测试在最终 16 项聚焦回归中通过；未修改退台几何或新增退台屋顶方案。

所有新曲线只改变归一化高度函数。整体 roof_height、roof_pitch_degrees 的割线定义、ridge_axis、
overhang、有效层数的来源优先级保持。明确几何参数在文化提示、否定描述及未见风格描述变化下不变。

## Task F — 结构化诊断

移除 RoofGenerator 对 ParameterFault 的普通异常包装，移除 RoofGeometryContract.resolve 对求高错误的
Optional.empty 吞错。ParameterFault 直接保存 code，不再从异常字符串切割恢复该 code。
`UnifiedGeneratorRouter.java:246` 把 typed fault 放入 `GenerationDiagnostic.capabilityGap`；
外层路由 code 保留既有 generator_exception 兼容约定，精确错误码位于 typed gap 并由 compiler 直接消费。
`ComponentEmitPass.java:171,234` 在绑定/GenerationHub 后保留结构化对象，普通程序异常仍走既有失败通道。
GenerationDiagnostic 的原二参数构造保持兼容，旧无 gap 的序列化省略新增 null 字段。

生产 GenerationHub 非有限折点回归得到：

```json
{
  "code": "E_ROOF_GEOMETRY_INVALID",
  "path": "components[].params.roof_profile_knots[1][1]",
  "details": {
    "component_id": "roof",
    "host_id": "mass",
    "parameter": "roof_profile_knots[1][1]",
    "parameter_support": "UNSUPPORTED",
    "repair_policy": "PRESERVE_USER_REQUIREMENTS_AND_REPLAN"
  }
}
```

实际 gap 还保留 original_parameters、design_sources、dimensions 和建议；示例只摘录身份与定位字段。
JSON 无法合法表达 NaN；测试通过直接生产 GenerationHub 调用验证此防线。
其余非法折点、错误端点、数量超限及模式冲突通过完整 ComponentPlanCompiler 验证拒绝且不修改输入计划。
完整回归发现旧 requiredEmptyPatches 用例依赖外层路由 code；保留该信封而非修改其断言，
同时保留完整 typed gap，未退回字符串解析。已有非剖面专用生成器仍有历史异常字符串适配，
未把这次修复报告为全系统异常清理完成。

## Task G — 设计权威审计

使用 `.cursor/skills/formacraft-design-authority-audit/SKILL.md` 并阅读要求的六份现行架构文档。
主链保持 LlmPlan → Compiler → GenerationHub → BlockPatch → Preview → Confirm/Apply/Undo。

| Finding / 位置 | 规则与 owner | 分类 | 影响与验证 |
|---|---|---|---|
| RoofProfile / Schema / prompt | 用户/LLM 指定数学模式、指数、折点；Java 校验执行 | GEOMETRY / FORMAT_REPAIR | 合法自由组合，不要求文化模板；Python/生产正反用例 |
| 控制点与数值预算 | Java 限定有限输入及执行预算 | HARD_CONSTRAINT | 非法值可定位拒绝，不重排明确设计 |
| StyleRoofGeometry.profile | 明确设计先于旧文化缺省 | GEOMETRY；旧缺省 WARN | 显式 profile/hang/height 在中文、英文否定和未知风格提示下保持 |
| makeRoofComponent | 既有类型决策先于行程数学 | GEOMETRY | SHED 不再按双坡半程求维度；未新增关键词 |
| GenerationHub typed fault | Java 保留能力边界 | HARD_CONSTRAINT | 组件/宿主/字段/来源不被普通异常吞掉 |
| 捕获与预览 | 同一生产终态，只增加证据元数据 | GEOMETRY | 无独立预览、证据生成器或世界写入授权 |

审计结论：新增数学能力 PASS；历史缺省风格推断维持 WARN，无新增 DESIGN_OVERRIDE。
旧 identity/defaultRise/resolveDefaultRoofType/hasRoofFeature 的缺失字段推断仍需未来退出，未扩大其语言范围。
未新增 preset、typology 或建筑类型枚举；现有显式 preset 正/反用例随完整测试复测。
DESIGN_DECISION_INVENTORY.md 新增 B.1 六项，未删除此前风险。

前后计划：`piecewise_linear + 原始折点 + USER_EXPLICIT` 以前不被支持，现在保留所有字段后执行；
`power + 缺失/非法 exponent` 仍为失败，不补文化指数；`linear + exponent=2` 明确冲突，不偷偷改模式。
同一字段的高权威 canonical knots 胜过低权威陈旧别名，输入对象仍原样保留。

## Task H — 连续、采样、体素和最终占用

连续 Y=eaveY+(H−1)f(t)，整数标高沿用 Math.round；未调整用户高度来增加视觉陡度。
PR01 在同一生产证据 JSON 中记录连续归一化曲线、逐 XZ 连续 Y、量化 Y、最终实际 roof Y，
并在已有剖面渲染图叠加连续线/量化标记。不是另一套预览几何，也不代表真实楼梯模型。
PR02 验证明确平台和分段折线；PR07 验证 65×15、H=2 的量化平台不被人为增高。
其他生产回归验证端点、完整投影、六邻接连通、合法 BlockState、平移一致性、保护区域与旧终态审计。
没有以更尖的宝顶方块“修复”攒尖平台；ApexGeometry 的几何语义保持只读。

## Task I — AI repair 边界

本阶段没有启用三个屋顶参数错误码的自动 AI 修复。新增
[ROOF_PARAMETER_AI_REPAIR_FOLLOWUP.md](ROOF_PARAMETER_AI_REPAIR_FOLLOWUP.md)
规定保留上下文、锁定用户字段、局部 proposal、完整候选编译、最多两次、去重、超时和取消。
没有新建并行修复器，也没有把模拟或静态检查报告为在线 Provider 实测。

## 生产证据与完整验收

B.1 交付证据已补齐落盘：
- [样本清单](samples/phase_02_4_3_b_1/manifest.json)：45 个生产样本（35 个历史保留 + 10 个新增 PR01–PR08），总计 85,427 个最终体素、42,121 个屋顶归属体素。
- [指纹与门禁核验](samples/phase_02_4_3_b_1/verification.json)：记录源码指纹、输入指纹、渲染指纹、清单指纹及远程 CI（Actions Run #47522151103，Architecture / Java / Python / Quality Gate 4/4 PASS）。
- [逐体素历史回归比较](samples/phase_02_4_3_b_1/regression-comparison.json)：全部 18/18 `phase_02_4_2_5_b` 与 35/35 `phase_02_4_3_b_0` 历史冻结样本的完整 `finalVoxels`（坐标、BlockState、writer、role）逐项比对 **100% 一致**。

B.1 审查发现的入口收口项（Strict Schema 开放参数表达、关联剖面参数继承、Java/Python 共享校验夹具、能力矩阵细化）已在 [B.2 交付报告](PHASE_02_4_3_B_2_DELIVERY_REPORT.md) Task 0 中一并关闭并验证。

## 未支持能力与验收限制

翼角、三维檐线、独立多层面、独立逐面坡度、完整屋脊网络及楼梯/半砖大规模重写不在 B.1。
保留量化平台和原生专用屋顶；可用指数受技术预算限制，不是任意实指数编辑器。
未执行 Minecraft 真机、真实楼梯/半砖碰撞模型观感验收或在线 LLM Provider 测试。
当前工作区修改没有远程 CI 运行记录；只报告下面实际完成的本地检查。
完成后停在 B.1，不自动进入 B.2。
