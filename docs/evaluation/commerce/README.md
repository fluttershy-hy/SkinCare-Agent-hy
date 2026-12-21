# 主 Agent 与专家协作、真实产品＋模拟商业演示

产品事实使用 Open Beauty Facts 官方导出。所有商家、报价、库存、仓库、运费与税费均为模拟数据。没有交易写入、支付或退款接口。

## 架构与边界

外层复用 ChatWorkflow 的单轮 DAG，顺序为需求整理、产品研究、Java 约束检查、报价比较、排序、主 Agent 汇总、Java 最终校验、原有事务保存。DAG 的专家节点内部运行有界 AI Services 工具循环，因此整体运行同时包含 DAG 和 AgentLoop。

```mermaid
flowchart LR
    A[恢复同会话状态与需求版本] --> B[整理需求 / 必要追问]
    B --> C[产品研究节点]
    C --> D[Java 过敏与资料约束]
    D --> E[报价比较节点]
    E --> F[排序与主 Agent 汇总]
    F --> G[Java 最终校验]
    G --> H[原有事务保存]
    C -.按需.-> R[研究专家：独立上下文内有界工具循环]
    E -.按需.-> Q[报价专家：独立上下文内有界工具循环]
```

图中实线为外层 DAG；虚线表示节点内部调用，不是 DAG 回边。明确条码或简单报价可以跳过专家模型，直接调用工具。

- 主 Agent 的宿主整理需求、读取已确认画像并复用现有追问。主模型可以直接查询指定产品，也可以通过 researchAgent / quoteAgent 工具派发专家。主模型只返回经过工具取得的标识或简短说明，金额和最终约束状态由 Java 决定。
- 产品研究 Agent 使用独立任务上下文，仅有 searchCatalog、details、knowledge。可以调整查询和查看详情。无报价计算、画像写入或交易权限。
- 报价 Agent 仅有 offers 和 calculate。报价数量、地区、预算、候选白名单由服务器冻结，模型不能传入金额。最多比较两款候选；计算结果保留缺货、超预算、不可配送和规格失效状态。
- 明确条码查询、单产品报价和资料复用可直接使用 Java 工具。direct 模式全部使用确定性工具，避免为了角色齐全增加模型调用。
- single 对照模式在同一轮内复用一个 AI Service 及任务内记忆，按阶段使用同一套目录、详情、知识、报价和计算实现。专家不保存主会话历史，只有最终响应和本轮推荐状态进入已有会话存储。

源码入口为 commerce/AgentCollaboration.java、Collaboration.java、CatalogStore.java、CatalogImporter.java、DemoCommerce.java，以及 chat/ChatWorkflow.java 的 recommendation 节点。LangChain4j 仍为 1.22.0，未引入 agentic 模块。新增 commons-csv 1.14.1 读取真实 TSV，未更换技术栈。

任务携带 taskId、traceId、需求版本、角色、候选 ID、规格键和冻结条件。结果包含状态、真实产品事实或已计算报价、来源、未知项、模型/工具次数、耗时和可用 token。每轮创建新任务，不把旧版本报价当成新报价。

## 数据下载、导入与初始化

官方数据页 https://world.openbeautyfacts.org/data 提供以下导出，本次实际使用 CSV 压缩文件：

`https://static.openbeautyfacts.org/data/en.openbeautyfacts.org.products.csv.gz`

实际格式为 gzip 内 UTF-8 制表符分隔 CSV。核对字段包括 code、product_name、brands_en、categories_tags、quantity、ingredients_text、last_modified_datetime、countries_tags。注意品牌字段是 brands_en。缺失的配方版本保持未知，销售国家不冒充市场配方版本。

```bash
bash scripts/download-obf.sh data/obf-export.csv.gz
mvn -DskipTests package dependency:build-classpath -Dmdep.outputFile=target/commerce-classpath.txt
java -cp "target/classes:$(cat target/commerce-classpath.txt)" com.skincarecopilot.commerce.CatalogCli import data/obf-export.csv.gz 250
java -cp "target/classes:$(cat target/commerce-classpath.txt)" com.skincarecopilot.commerce.CatalogCli import data/obf-export.csv.gz 5000
java -cp "target/classes:$(cat target/commerce-classpath.txt)" com.skincarecopilot.commerce.CatalogCli simulate jdbc:h2:file:./data/skincare
```

PowerShell 在 Maven 编译后使用以下 classpath，导入参数相同：

```powershell
$cp = 'target/classes;' + (Get-Content target/commerce-classpath.txt -Raw).Trim()
java -cp $cp com.skincarecopilot.commerce.CatalogCli import data/obf-export.csv.gz 250
java -cp $cp com.skincarecopilot.commerce.CatalogCli import data/obf-export.csv.gz 5000
java -cp $cp com.skincarecopilot.commerce.CatalogCli simulate jdbc:h2:file:./data/skincare
```

导入/生成命令需要在应用停止时执行，避免 H2 文件锁冲突。离线文件可以直接传入 import。命令使用应用已有 schema.sql 和 H2，不启动模型。默认使用 data/skincare，也可传入独立 jdbc-url 做验证。原用户画像、会话和书籍数据不删除。

护肤筛选接受明确的面部、护肤、身体霜、乳、护手、防晒、洁面、精华和润唇类别，排除洗发、彩妆、香水、牙齿/口腔、指甲、除臭、沐浴和剃须类别。没有明确相关类别的记录不用于凑数。

幂等键为来源条码。真实规格键由条码和原始规格文本确定，不同规格报价不可混用。保留原成分文本和原始字段，派生类别、标准化成分、识别状态分开保存。无法解析的整段原文保存在 position=0 / UNPARSED，仍保留产品，不补造成分。

## 数据与署名

本次快照 SHA256 为 ffe9cca0ffa65f95a11f9d58524037fa54916d78ff7b100ec228699830ad70e0。先验证 250 条，再以 5000 为上限全量筛选。实际数量与异常统计见 results/import-250-fixed.json、results/import-final.json。

实际入库 2110 条唯一护肤产品，206 条成分文本不能按现有规则拆分，原文已保留。未达到 5000 条，不添加无关或虚构产品。重复执行更新相同标识，不产生重复产品。

产品数据库采用 Open Beauty Facts 数据页列明的 ODbL 1.0，内容采用 DbCL 1.0。产品资料归属 Open Beauty Facts contributors。源数据及派生数据库再发布时需遵循对应许可与署名。图片未下载。许可证链接为 https://opendatacommons.org/licenses/odbl/1.0/ 与 https://opendatacommons.org/licenses/dbcl/1.0/ 。

应用数据库位于被 gitignore 的 data/；本次官方导出保存在云环境 /workspace/library-files/openbeautyfacts/products.csv.gz，不随 Git 提交。测试商品只在测试专用内存数据库，不混入真实导入报告。

## 模拟商业规则

数据表为 catalog_product、catalog_ingredient、catalog_import、demo_offer、demo_warehouse、demo_shipping_rule、demo_tax_rule。产品事实与模拟商业字段分表，模拟表有 simulated=TRUE 检查和 generation_version。

规则配置在 src/main/resources/demo-commerce.json，版本 demo-v1、种子 202612。商家差价通过产品/规格/商家/种子的稳定 SHA256 派生，入库后查询不重新随机。多数产品有 2–3 家虚拟商家，部分无报价或缺货。初始化只插入不存在的模拟记录，保留已有记录。

- 人民币单币种，无真实汇率、实时价格和真实跨境税制。
- 每个方案单商家、单仓。模拟物流重量单独保存，不改写产品净含量。
- 商品小计 = 单价 × 数量；优惠按商品小计与模拟折扣率计算；优惠后商品金额用于包邮阈值。
- 模拟运费按发货区域到收货区域矩阵计算，续重向上取整。
- 模拟税费按配置地区税率和显式计税口径计算，不按距离计算。
- 总价 = 商品小计 − 优惠 + 运费 + 模拟税费。
- 金额使用 BigDecimal，两位小数 HALF_UP。校验数量、重量、金额和税率范围。报价返回规则标识与涉及报价/规则数据的指纹。

上海、华东、华北、华南、偏远为演示区域。北京/天津映射华北，广州/深圳映射华南，江苏/浙江映射华东，新疆/西藏映射偏远。只是演示矩阵，不需要精确地址或地图。

本次生成 4978 条模拟报价。规则初始数据与用户自行修改的模拟记录分开看待，不把模拟价格解释为品牌档次或真实质量。

## 约束、版本与前端

Java 复用成分别名表检查过敏原，约束结果仍为 PASS/FAIL/UNKNOWN。OBF 有成分文本不等于完整配方已核实，实际产品可能仍显示 UNKNOWN。明确排除的候选不送报价专家。到手预算使用模拟最终总价，商品预算使用优惠后商品金额。

条件变动增加需求版本，复用仍有效产品资料，重新执行约束和受影响的报价。中途问概念不会清除推荐进度。报价校验重新计算金额并检查产品、规格、数量、地区、任务作用域。用户画像或过敏信息不发送到产品数据源，批量下载无用户参数。

现有聊天页面新增推荐卡片与报价明细，历史回复恢复时也显示。保留原有布局和背景。卡片展示真实名称、品牌、规格、成分原文、来源，以及虚拟商家、模拟库存、仓库、分项价格和规则版本。均明确显示模拟声明，无购物或支付链接。

## 预算与配置

沿用现有模型密钥和兼容地址。默认每轮模型调用最多 16、工具入口调用最多 32、总任务预算 90 秒，每任务模型调用最多 8、工具调用最多 8、45 秒。HTTP 最多 15 秒且不超过剩余任务预算。结构化纠错共享一次上限。外层 DAG 节点仍有原有 60 秒超时，先达到的限制生效。被拒绝的调用不会执行数据库写入。

.env.example 中 SKINCARE_COLLAB_MODE 可设 supervisor、single 或 direct。SKINCARE_COLLAB_ENABLED=false 可关闭协作。所有模式都保留 Java 规则和报价计算。

诊断开关 SKINCARE_COLLAB_CAPTURE_TRANSCRIPTS 默认关闭。原始模型输出只在显式测试诊断时记录，报告不包含密钥或内部推理内容。常规日志记录 taskId/traceId/role/status/耗时与次数。

## 验证命令与证据

```bash
mvn test
mvn -Dtest=CommerceTest,AgentCollaborationTest,CommerceWorkflowTest test
```

固定构造商品以“测试”命名，测试源使用专用条码和内存库。模型测试通过本地 HTTP 模拟模型执行真实 AI Services 工具循环，synthetic usage 仅用于计量断言，不当成真实消耗。真实导入报告与模拟测试结果分开保存。

```bash
SKINCARE_COMMERCE_HTTP=true mvn -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Dtest=CommercialHttpLiveTest test
SKINCARE_COMMERCE_REAL=true mvn -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Dtest=CommercialRealComparisonTest test
```

前者使用实际登录及聊天 HTTP、真实 OBF 目录、模拟商业数据和 direct 模式，验证五轮更新。后者显式使用真实模型，在同一快照、规则、模型和任务上运行 single/supervisor 小样本。云环境证书参数按本机情况配置，未关闭 HTTPS 验证。

实际测试数量、失败和复测、对照结果见 results.json。真实模型仅一个任务，不能证明多 Agent 更好、稳定耗时或推荐准确率。专家失败会记录 FAILED，降级结果和正常专家结果分别可见。


## 回放中发现并修复的问题

- 官方导出存在短行，按表头直接取字段会越界：导入器现在记录 malformedRows 并继续，不把短行误当成完整资料。
- DeepSeek JSON 模式要求提示中含 JSON；single 对照入口已补齐。同时校验状态枚举和 answer 字符串，避免格式看似合法却无法使用。
- 单 Agent 曾未调用目录查询便声称无结果：现在 Java 检查实际查询次数，最多纠错一次，仍失败则记录失败并使用受限目录工具降级。新增回归测试。
- 社区类目将身体霜和眼霜归入广义 cream：面霜推荐现在额外检查原始类别和名称，排除明显身体/眼部用品及药用商品；源记录仍保留。新增回归测试。
- 五轮 HTTP 回放还发现“配送地区改到偏远”被旧需求提取正则同时识别成销售市场，造成不必要的重新查目录：已将配送与产品市场提取分开，并增加“市场不变、候选资料复用”的断言。
- 两个 Maven 进程同时编译 target 导致一次 class 截断错误：该次未发模型请求；后续构建均顺序执行。

results/real-before-query-guard.json 保留修复前的真实模型回放，作为故障证据。最终结果以 results.json 所引用的最终文件为准。质量标注没有被放宽来让测试通过。


## 代码与测试索引

| 文件 / 包 | 责任 |
| --- | --- |
| commerce/Collaboration.java | 任务、状态、结果、用量契约 |
| commerce/AgentCollaboration.java | 主模型、专家工具循环、工具白名单、执行预算、single/direct 对照 |
| commerce/CatalogImporter.java、CatalogStore.java、CatalogCli.java | 官方文件导入、原始字段、成分切分、目录查询和离线入口 |
| commerce/DemoCommerce.java | 幂等模拟数据及确定性运税计算 |
| recommendation/Recommendation.java、RecommendationService.java | 原有需求状态扩展、约束、版本、复用、排序、最终渲染 |
| chat/ChatWorkflow.java、SkinConsultation.java | 原 DAG 推荐节点、沿用会话追问状态与最终保存 |
| schema.sql、demo-commerce.json | 原 H2 初始化机制及演示规则配置 |
| static/js/recommendations.js、main.js、css/app.css | 推荐卡片、历史恢复、模拟金额明细 |
| commerce/CommerceTest | 导入、分类、幂等初始化、成分别名原始保留、金额及物流边界 |
| commerce/AgentCollaborationTest | 真实 AI Services 配本机模拟模型，验证两专家循环、单 Agent、权限、次数、超时、无查询假无结果 |
| chat/CommerceWorkflowTest | 固定五轮回放、版本、资料复用、画像不变、用户隔离、缺区域追问 |
| chat/RecommendationIntegrationTest | 继承的推荐约束回归：别名、UNKNOWN、预算未知、市场版本、更新条件和生成不可绕过过滤 |
| commerce/CommercialRealComparisonTest | 显式启用真实模型，两模式同快照/任务对照，保存实际响应及用量 |
| chat/CommercialHttpLiveTest | 实际登录、CSRF、聊天 HTTP 与真实目录的五轮演示回放 |

固定本机模型样例只使用测试条码 990… 与“测试”名称，不进入实际目录。mock-single / mock-supervisor 的 token 是测试服务器返回的合成计数，不能用作模型费用或效果结论。


## 最终真实模型小样本对照

同一任务“找基础保湿面霜，避开香精，到手预算150元以内，收货华东”，相同 deepseek-flash、OBF 快照、模拟报价和工具实现，分别运行一次：

| 模式 | 业务闭环 | 耗时 ms | 模型调用 | 工具调用 | 输入 tokens | 输出 tokens |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| single | 通过 | 15649 | 6 | 8 | 22407 | 556 |
| supervisor | 通过 | 10687 | 11 | 12 | 21397 | 891 |

协作回放实际出现 PRODUCT_RESEARCH、MAIN_RESEARCH、QUOTE_AGENT、MAIN_QUOTE、MAIN_SUMMARY，均为 SUCCESS，没有用普通查表冒充专家。得到的同一组候选包括 Ultra Hydrating Gel Moisturizer 与 Natural Restorative Moisturizing Cream；模拟总价来自 Java，例如虚拟商家2的 55.50 元方案。完整配方核实状态仍是 UNKNOWN，未被改成 PASS。

这里的“通过”只指取得实际目录候选、执行 Java 约束及预算计算、取得可用模拟方案并通过输出校验，不代表医学适用性或推荐准确率。没有配置可靠模型单价，因此只报告 token，不估算金额。每种模式仅一个任务；顺序执行受网络、模型服务与缓存影响，不能依据此表声称协作模式更快、更好或更便宜。角色提示及上下文拆分本来就不同，不属于完全同提示词实验。

原始最终结果为 results/real-comparison.json；修复前失败不计入最终样本通过率，单独保留供复核。完整默认测试统计为 results/default-tests.json。


## 实际五轮 HTTP 回放

已通过真实注册、CSRF 和聊天接口运行，使用真实 OBF 目录＋模拟商业数据。此回放设为 direct，五轮模型调用均为 0；用于验证外层 DAG、保存与状态更新，不代替上面的真实专家模型对照。

| 输入 | 需求版本 | 目录资料复用 | 行为 |
| --- | ---: | --- | --- |
| 找基础保湿面霜，收货华东 | 1 | 否 | 返回实际目录候选和模拟商家报价 |
| 避开香精 | 2 | 是 | 重新执行成分别名及排除检查 |
| 到手预算150元以内 | 3 | 是 | 重算含运税总价和预算状态 |
| 配送地区改到偏远 | 4 | 是 | 保留销售市场不变，重算配送，出现不可配送/缺货状态 |
| 查看最终推荐 | 4 | 是 | 保留条件，不把先前地区的可配送状态沿用到偏远地区 |

例如 Ultra Hydrating Gel Moisturizer 在华东的一家虚拟商家方案为 55.50 元模拟到手价；改变地区后不能继续沿用这一可配送结果。临时“避开香精”没有写入长期过敏史。原始每轮回答、状态和金额见 results/real-http-multiturn.json；实际 DAG 节点状态、跳过分支和最终保存日志见 results/http-dag-log.txt。默认全套最后复测为 165 项，161 通过、4 项条件测试跳过，零失败、零错误；两项本轮真实测试已另外显式启用通过。
