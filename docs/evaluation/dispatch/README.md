# 第一、二轮：可解释派发、精简专家回传与对照评测

本轮修改复用原 Java、Spring Boot、LangChain4j AI Services、推荐 DAG 与跨轮状态；没有增加 Agent 角色或通用调度平台。这里的专家在节点内部执行有界工具循环，外层 DAG 仍无回边。

## 实际派发方式

DispatchPolicy 决定当前允许哪条路径：

| 情况 | 路径 | 模型的职责 |
| --- | --- | --- |
| 指定产品、基础类别筛选 | DIRECT_TOOL | Java 直接查目录，无需模型确认 |
| 仅修改预算、数量、配送区域 | REUSE + DIRECT_TOOL | 复用候选资料，Java 重新检查及计算 |
| 有产品比较、证据补全、详情研究需求 | MODEL_CHOICE | 主模型选择现有工具或 PRODUCT_RESEARCH |
| 多候选、多报价且有比较需求 | MODEL_CHOICE | 主模型选择报价工具或 QUOTE_AGENT |
| 主模型实际调用专家工具 | WORKER | 专家独立上下文执行工具循环 |
| 主模型实际选择直接工具 | DIRECT_TOOL / MODEL_TOOL_SELECTION | 记录实际选择，不强制专家 |
| 缺少必要条件 | NEEDS_INPUT | 复用现有单问题追问，不启动研究 |
| 没有可报价候选 | SKIP | 不为凑流程生成报价 |
| 模型或专家失败 | DIRECT_TOOL / FALLBACK | 仅用剩余预算尝试确定性工具，记录失败与降级 |

这是一版可测试的保守策略：Java 用明确的请求特征与结构条件开放路径；复杂任务中的工具选择由主模型完成。没有新增“派发判断模型调用”，也不把关键词规则描述为通用语义分类器。没有把“三轮”作为硬门槛，没有把本地查表包装成并行 Agent。

每条 Decision 包含 traceId、requirementVersion、stage、path、worker、source、reasons、policyVersion=dispatch-v1。权限、模型与工具次数、任务超时、共享一次纠错预算继续由 Java 执行。请求修改条件后创建新 Run；继续使用现有 Recommendation.State 和 SkinConsultation 状态，没有另建跨轮事实来源。

## 专家回传与证据

完整 Product、成分原文和全部 Java Quote 保留在当前 Run 及原有响应数据中，用户卡片仍可显示资料和金额分项。传给主模型的专家工具结果改为 ExpertHandoff.Payload：

- traceId、需求版本、状态。
- 候选 ID、名称、规格标识、来源 URL。
- 从实际目录及既有成分解析派生的短事实，每个事实带 evidenceRef；不让额外模型补造成分功效。
- 最多四条精简报价，金额直接使用 Java 已计算结果。
- 明确的资料缺口和模拟声明。

只有当这些事实不足时，主模型才可显式调用 productEvidence 或 quoteEvidence 读取原始证据。引用只在当前 Run 的私有映射中解析，检查证据类型和需求版本引用，不从跨用户全局存储取证据；旧引用、未知引用会拒绝。新增测试覆盖精简回传、按需补读和旧版本引用拒绝。

每次回传记录 rawUtf8Bytes、sentUtf8Bytes、itemCount 与 evidenceRefs。字节不是 token，不能据此直接声称模型费用下降。SKINCARE_COLLAB_HANDOFF_COMPACT=false 只用于原文/精简格式对照；不会关闭 Java 业务校验。

## 实际文件

| 文件 | 修改用途 |
| --- | --- |
| src/main/java/com/skincarecopilot/commerce/DispatchPolicy.java | 路径资格与解释原因 |
| src/main/java/com/skincarecopilot/commerce/ExpertHandoff.java | 精简事实、证据引用、回传指标 |
| src/main/java/com/skincarecopilot/commerce/AgentCollaboration.java | 决策执行、模型实际选择记录、专家回传、证据工具、预算内降级与汇总纠错 |
| src/main/java/com/skincarecopilot/commerce/Collaboration.java | 响应报告追加派发与回传记录 |
| src/main/java/com/skincarecopilot/recommendation/RecommendationService.java | 接入本轮请求、复用/追问记录、比较请求入口 |
| src/test/resources/evaluation/dispatch-cases.json | 30个中文固定场景 |
| src/test/java/com/skincarecopilot/commerce/DispatchReplayEvaluationTest.java | 三种模式的同会话多轮协议回放 |
| src/test/java/com/skincarecopilot/commerce/DispatchPolicyTest.java | 策略确定性检查 |
| src/test/java/com/skincarecopilot/commerce/AgentCollaborationTest.java | 现有循环测试扩展：证据、直接工具选择、降级、汇总纠错 |
| src/test/java/com/skincarecopilot/commerce/HandoffAblationTest.java | 仅切换回传格式的隔离对照 |
| src/test/java/com/skincarecopilot/commerce/DispatchLiveEvaluationTest.java | 同任务真实模型小样本及定向复测 |
| scripts/evaluate-dispatch.sh、report-dispatch-evaluation.py | 可复现实验和中文报告 |
| .env.example、README.md | 配置与入口说明 |

原 ChatWorkflow 已通过 RecommendationService 进入上述逻辑，无需更换图或 Controller。

## 先基线，再改造

baseline-source.tar.gz 保存本轮开始时的业务源码、资源、pom 与共享回放驱动器，不含 .env、密钥、数据库或模型文件。baseline-manifest.json 保存冻结业务文件哈希。基线源码真实编译执行，未凭历史描述生成“改造前”数据。新旧使用相同固定商品、30个场景和本机模型协议驱动器，各运行 direct / single / supervisor，共90条场景结果。

基线的 C1“比较两款保湿面霜的成分差异”没有进入推荐，仍如实计为未达预期；没有通过改题隐藏失败。F1/F2 的单Agent报价降级缺失也计入基线失败。测试代码的 dispatch.baseline=true 允许记录这些旧行为；改造版默认断言全部业务预期成立。

`comparison.md` 用中文列出每题输入顺序、前后是否满足预期与调用次数。原始回答、约束、报价、条件版本、工具任务及派发路径见 baseline-replay.json.gz / current-replay.json.gz。这里“业务预期通过”是确定性任务与约束检查，不是自然语言质量或医学适用性得分。模拟器只驱动工具协议，不模拟真实模型理解能力，未返回 token 计数。

人工复核.tsv 的语义质量列保留待复核；不得把90条确定性结果当作90条真实模型回答质量结论。

## 命令

```bash
mvn test
mvn -Dtest=DispatchPolicyTest,AgentCollaborationTest,HandoffAblationTest,DispatchReplayEvaluationTest test
bash scripts/evaluate-dispatch.sh
```

以上使用本机模拟模型和测试专用 H2，不需要付费密钥，不读取或修改真实用户画像。PowerShell 的测试参数可以写为 `mvn "-Dtest=DispatchPolicyTest,AgentCollaborationTest,HandoffAblationTest,DispatchReplayEvaluationTest" test`。重跑完整前后对照可使用 Git Bash 的脚本。

真实模型对照显式启用，沿用项目已有密钥、地址与模型，会产生模型调用：

```bash
SKINCARE_DISPATCH_LIVE=true mvn -Dtest=DispatchLiveEvaluationTest test
```

冻结源码也运行了相同的两个真实任务、三种模式。云环境真实测试使用 JVM 信任库参数 `-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts`，未关闭 HTTPS 校验；基线通过 spring.datasource.url 指定相同的实际 OBF 数据库。真实任务共享产品数据快照、模拟商业规则、模型与工具实现；各角色提示、上下文隔离和派发策略是实验变化。没有引入价格服务、并行查询或模型费用单价。

## 失败定位与修复

1. 比较请求入口遗漏：原 handles 只认“推荐/找/选/挑”等表达，C1没进入商品流程。补齐明确护肤产品比较入口，概念解释仍保留原路由。
2. 单Agent缺少报价失败恢复：原 singleQuote 只记失败；现在和专家一样，使用剩余预算尝试 Java 报价工具，不把失败任务标为成功。
3. 真实汇总误拦截：原始输出为“部分条件符合，其他项尚未核实”，现有规则因 UNKNOWN 项拒绝“符合”；纠错又未携带这个具体原因，重复失败。保持校验，补充提示词，重试携带原始输出、实际检查状态和具体拒绝原因；新增回归测试。JSON格式异常也进入同一最多一次纠错逻辑。
4. 实际工具选择缺日志：主模型具备专家派发资格也可以直接计算。补记 MODEL_TOOL_SELECTION 的 DIRECT_TOOL，避免只看到资格、误以为一定调用专家。

first-pass-replay.json.gz 与 current-live-first-pass.json 保存修复前故障；最终结果与定向复测分开保留。真实复杂任务首轮汇总降级仍计入故障记录，没有删除。

## 解释结果时的边界

原文/精简回传的隔离测试固定了提示词、工具回复、派发、候选与报价，只切换格式；检查模型/工具调用和报价不变，再测实际请求字节。固定长原文测试的压缩量不代表所有真实产品的压缩量。

真实模型每个任务每模式只有一次，复杂任务另有一次故障修复复测。不能估计稳定P95、推荐准确率或宣称多Agent优于单Agent。固定协议测试的P50/P95只用于观察本机执行，不是模型生产性能；各任务复杂度和冷启动、缓存、网络会影响耗时。

本轮没有全面改善RAG、推荐文案或产品资料完整性。原有UNKNOWN状态保留；真实回答及来源留给人工复核。没有配置可靠模型单价，因此只报告实际 token，不推算费用。


逐轮完整回放使用 gzip 保存，避免重复原文撑大仓库；数据未删减。报告脚本可以直接读取 .json.gz，解压后是可审阅的 JSON。中文逐题表直接打开 comparison.md 即可。


## 本次验收结果

- 完整默认测试：`mvn -q test`，176项，171通过、5项显式外部条件测试跳过，失败0、错误0。结果明细见 default-tests.json。
- 固定协议回放：30场景 × direct/single/supervisor。改造前分别29/30、27/30、29/30，改造后全部30/30；全部回放中的约束违规为0。改造前失败保留，没有修改期望来通过。
- 协作模式在这组固定场景的模拟模型请求合计376→87。这是固定任务集的协议调用数，不能写成真实线上成本节省比例。
- 精简回传隔离测试：调用数10→10、工具调用7→7、最终报价相同；所有模型请求的UTF-8字节约减少20%。该fixture提供的是预设usage计数，未把它当作真实token或费用。
- 两个真实任务、三种模式均完成商品与报价闭环。基础任务协作模式模型调用11→0；复杂任务首轮汇总降级，补充提示和具体纠错原因后定向复测通过，最终调用11→10。复杂复测的输入token21342→21677，并未下降；不能声称复杂任务必然更省。
- 真实复杂任务复测由主模型直接调用报价工具，未强制派发报价专家；首轮回放和确定性测试实际执行过报价专家循环，分别留有任务记录。

真实逐项对照见 live-comparison.json，最终原始回答见 current-live-final.json。复杂任务的最终行注明来自 current-live-summary-recheck.json，其余来自原始本轮测试；不能把定向复测伪装成没有发生过失败的整批结果。

运行环境为Linux、Temurin JDK21.0.9、Maven3.9.11；项目编译目标仍为Java17，未改依赖版本。真实模型为deepseek-flash，OBF目录2110条、数据快照与demo-v1报价规则保持一致。
