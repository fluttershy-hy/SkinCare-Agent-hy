# 商品推荐最小闭环

在现有聊天窗口输入「我是干皮，想找基础保湿产品，避开香精」。继续输入「避开香精」「预算150元以内」「我已经有面霜，只需要精华」可修改本次条件。推荐记录按账号和会话保存，重启后从原有 consultation_state 恢复。历史结构缺少推荐字段时按空状态读取。

## 实际实现

`ChatController → ChatWorkflow → recommendation.prepare → acquire → verify → check → rank → generate → validate → response.join → response.save`。

缺少目标或预算币种、与确认过敏史冲突时，prepare 分支直接生成一个具体问题。字段和实际展示的问题复用 SkinConsultation，条件与候选缓存使用 ChatService.SessionState 新增的 recommendation 字段，仍通过现有事务保存一次。概念解释继续走原聊天分支。

首版针对明确表达的保湿需求，支持面霜、乳液、精华，采用有限规则整理条件。肤质取确认档案，没有档案时只保留用户明确自述，不根据症状诊断。推荐正文由 Java 根据检查结果生成和再次校验，推荐路径不调用生成模型。普通聊天和成分分析原有模型输出纠错上限仍为一次。

候选数据依次来自当前用户已保存的资料、现有品牌目录、Open Beauty Facts、现有 Tavily 搜索客户端。已有用户确认包装资料时优先使用，避免不必要的联网。外部网页由既有 OfficialIngredientService 核验，搜索摘要不作为成分表，聚合榜单不当成具体商品。来源记录分别保留，不将不同页面或版本拼成配方。

本地已确认完整包装资料可支持成分排除检查。社区成分文本、普通网页提取结果仍保留完整性未知。既有提取器没有证明完整性或当前配方版本的能力，因此本版不会把它的输出升级为完全核实的资料。市场、规格、配方版本无法取得时保留空值，展示时说明未知。

## 规则和排序

每条检查分别产生 PASS、FAIL、UNKNOWN，并保存理由。任何明确失败导致候选 FAIL，存在未知项则为 UNKNOWN，全部必需检查通过才为 PASS。未知项与通过候选分段显示，FAIL 只在排除说明中展示。

- 复用 IngredientNames 的名称与别名标准化。Parfum / Fragrance 与香精同名匹配，未知名称只字面匹配。
- 完整成分未知时，即便没命中也不能通过排除约束。
- 预算为明确上限时，缺少核实价格或同币种资料为 UNKNOWN。没有接入实时价格服务。
- 明确市场或版本不一致为 FAIL，缺失为 UNKNOWN。SKU 不被当成配方修订版本。
- 产品名称中的保湿用途作为目标相关性线索，不能证明成品效果。没有对应说明时目标相关性为 UNKNOWN。
- 排序先按 PASS、UNKNOWN、FAIL，再优先已有用户确认包装资料，最后以产品标识稳定排序。每条记录保留排序原因，没有不可解释的模型总分。
- 软偏好独立保留，资料不支持时不宣称满足。条件版本变化后重新计算检查，不复用旧通过结果。

同类目和市场的有效候选资料可在缓存期内复用。类别变化时获取新候选，同时重新检查仍有效的旧候选。澄清尚未完成时保留原缓存标识，避免把面霜缓存错标成精华缓存。

## 配置

无需新增密钥。OBF 匿名使用，备用搜索复用 SKINCARE_SEARCH_API_KEY。

| 配置 | 默认 | 含义 |
|---|---:|---|
| SKINCARE_RECOMMEND_OBF_ENABLED | true | 是否读取社区 API |
| SKINCARE_RECOMMEND_MAX_CANDIDATES | 5 | 本轮最多候选，允许范围 1–10 |
| SKINCARE_RECOMMEND_MAX_SEARCHES | 2 | 数据源查询次数，允许范围 0–3 |
| SKINCARE_RECOMMEND_MAX_VERIFICATIONS | 3 | 网页核验次数，允许范围 0–5 |
| SKINCARE_RECOMMEND_BUDGET_SECONDS | 30 | 外部操作总时间预算，允许范围 1–45 秒 |
| SKINCARE_RECOMMEND_CACHE_SECONDS | 1800 | 资料缓存期，最长一天 |

预算在调用前检查，HTTP 超时不超过剩余预算或十秒。数据库和本地检索仍受现有 DAG 节点超时机制管理。取消或中断时不继续发起新的外部调用。

## Open Beauty Facts 核对

文档入口为 https://world.openbeautyfacts.org/data ，该页面链接通用 Product Opener API 文档 https://openfoodfacts.github.io/documentation/docs/Product-Opener/api/ 。

本次真实请求过以下接口，HTTP 均返回 200：

- `/cgi/search.pl?search_terms=moisturizer&search_simple=1&action=process&json=1&page_size=3`，当次返回 count=244，前 3 条均有 ingredients_text。这只是该查询的返回记录，不代表全库规模或中国市场覆盖率。
- `/api/v2/product/3337875597210.json?fields=code,product_name,quantity,ingredients_text,countries_tags,last_modified_t`，status=1，取得上述字段。quantity 为 236ml。

读取的字段为实际响应中的 code、product_name、quantity、ingredients_text。countries_tags 表示记录的销售国家，未拿来断定某个国家的配方版本。未发现能据此证明当前完整配方、可靠价格或中国市场覆盖的字段。

接口适合提供候选线索，完整性和版本必须继续保留未知。数据源通过 RecommendationCandidateSource 可替换。数据来源在回复中归属 OBF，数据库许可应参照官方数据页和其链接的许可说明。

## 验证

```shell
mvn test
mvn "-Dtest=RecommendationIntegrationTest,RecommendationSourceTest" test
```

固定测试商品名称均以「测试数据」标识，example.com 为测试来源，无参考项目数据。覆盖正常路径、别名命中、资料完整性、市场与版本、预算价格缺失、搜索和核验超时、空候选、多轮更新、问题澄清、拒答、概念插话、状态恢复、账号范围和输出篡改。

真实 HTTP 验证需要显式启用，它执行注册、画像确认和聊天请求，使用匿名 OBF、已有搜索密钥与现有本地精选知识检索。为隔离测试规模，未载入全文书籍向量目录。

```shell
SKINCARE_RECOMMEND_LIVE=true mvn -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Dtest=RecommendationLiveTest test
```

上述证书路径适用于本次云环境，普通本机按实际 JDK 信任配置运行。测试必须走应用 main 的已有代理初始化。未绕过 HTTPS 校验。

真实结果和实际多轮回复保存在 `target/recommendation/`。已保留首次代理未生效、第二次证书信任失败及中间复测结果，不能将 HTTP 200 的降级当成外部数据接入成功。最终真实测试额外断言必须取得 OBF 成分资料。

实际结果见本目录 results.json、live.json、multiturn.txt。没有以小样本声称推荐准确率、价格覆盖率或生产性能。原有聊天、成分分析、餐食、认证测试纳入默认回归。

## 本次真实结果

默认测试 147 项，失败 0、错误 0、跳过 2，通过 145。跳过项为本地重排模型未配置，以及显式启用的联网测试。推荐相关确定性测试为 19 项。之后单独运行真实联网测试 1 项，通过。

实际登录后的首轮推荐耗时 5658 ms，取得 5 条候选记录，其中 3 条来自 OBF，分别有 25、36、26 项成分文本。执行 2 次数据源查询和 2 次网页核验尝试，未报外部错误。完整性/配方版本仍未知，5 条均保留 UNKNOWN，未宣称满足香精排除条件。

同会话追加「预算150元以内」耗时 123 ms，复用资料，新增查询与核验均为 0，全部重新检查预算并保持 UNKNOWN。推荐路径模型调用为 0。上述耗时仅是这次观察值。

真实测试曾因测试入口未执行代理初始化和 JDK 证书信任失败而降级，记录分别保留在 live-first-proxy-failure.json、live-second-tls-failure.json。中间复测遇到单条社区成分格式不受支持，记录保留在 live-before-final-checks.json；最终实现按单条记录保留未知，避免影响其他候选。

当前排序依据是明确约束状态、已有包装资料优先和稳定标识。复杂自由语言条件、社区数据的中国市场覆盖、成品适用性和真实成交价格尚未验证。本轮保留现有成分提取器的完整性限制，后续若增加可靠的官方结构化数据源，可通过同一数据源接口补充。
