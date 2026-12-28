# 阶段三、四：专家上下文清理与长期普通偏好

本轮延续 `feature/context-management` 工作目录，保留阶段一、二以及原工作区改动。基线仍为远端c217581加此前已实现的阶段一、二。没有替换Java框架、DAG或业务数据库，也没有提交或推送远端。

## 阶段三：规则清理和稳定前缀

### 实际接入

ContextGuard的每次真实模型调用先经过PromptPrefix与ToolHistoryCompactor，再经过阶段一的L0和最终输入预算检查。聊天、成分、餐食与独立专家沿用同一保护入口；专家AI Services的后续工具往返同样会执行。图片HTTP入口沿用阶段一的独立传输限制，不假称适配了同一工具协议。

工具消息先检查call ID、工具名、成组结果配对、重复ID、孤立结果及未完成调用组。按完整调用组决定保留范围；不删除调用消息、不改调用参数或ID。默认保留最近一组工具结果，已确认画像永不清理。估算压力达到输入预算60%时，可把更旧、超过512估算字节的工具正文替换为明确COMPACTED占位，提醒只在授权范围内补查。原业务数据与框架中的原始工具结果不变，Java仍用完整对象校验。占位不伪造可持久补读引用。

每个AI Service包装器保管本次任务的清理状态。只有delegate成功返回后才commit；失败、取消或预算拒绝不推进。已经成功清理的旧结果在后续轮次保持同样的占位。状态仅在当前任务内，不把它当作跨轮缓存断点，也不写入新的全局会话历史。

### 稳定前缀与能力诚实

PromptPrefix稳定排序实际允许的工具集合，并通过规范化JSON重建工具定义，避免属性映射顺序扰动。系统规则不混入动态画像或requestId；动态事实继续放在后部数据上下文。规范化不会给专家增加任何工具。

记录prefix-v1及公共系统／工具schema／模型／输出结构的本地指纹。真实本地OpenAI兼容HTTP测试检查最终发送的system和tools内容相同，而不只是比较Java对象。

`SKINCARE_PROMPT_CACHE_MODE`支持UNSUPPORTED（默认，表示本适配层未启用／验证，并非断言供应商没有缓存）和由部署者明确配置的AUTOMATIC_PREFIX。后者只描述采用稳定构造以适配供应商自动缓存，不保证缓存命中。当前没有发送cache_control、显式断点、两阶段断点迁移或解析缓存读写token；EXPLICIT_BREAKPOINT配置被拒绝。普通token统计保持原有实际usage逻辑，未知缓存用量不填0。

认证后的`GET /api/context/capabilities`返回模式、估算方法与`cacheHitVerified=false`等能力说明。不把“共同前缀相同”当成真实缓存指标。

## 阶段四：SQL长期普通偏好

### 范围与事实来源

当前支持两种明确建模的普通选品偏好：

- TEXTURE：清爽、厚润、不黏、平价。作为软倾向保留；没有质地证据时不宣称产品满足。
- AVOID_INGREDIENT：希望避开的单个成分名称，使用现有小型别名表。是选品条件，不是过敏确诊或医学建议。

原用户画像仍是确认肤质和过敏信息的唯一存储来源。新表不复制画像，不自动从聊天、照片、摘要或第三人描述生成长期事实。当前入口是明确的页面／API提案，sourceTurnId可选且检查归属；没有新增模型自主记忆写工具或任意自然语言偏好提取器。

### 数据与确认流程

四张追加表：preference_owner（用户级revision）、user_preference（当前事实及无正文墓碑）、preference_proposal（限时提案）、preference_audit（操作元数据，无偏好正文）。MySQL与H2各自使用适配DDL。

页面“管理长期普通偏好”执行：填写→生成提案→展示具体类型和值→勾选确认→保存。提案10分钟有效，最多10项待确认；未确认不参与模型上下文或推荐。确认绑定提案ID和版本；编辑还绑定目标事实ID及其expectedVersion。消费后的提案清空正文，重复确认返回409，不能拿一句“好的”批准另一份内容。

最多24项有效普通偏好；服务端按类型规范化和限制长度，不接受新的临床诊断类型。相同类型和值会拒绝重复保存。列表、确认、编辑、删除均以登录Session身份为归属，不接受模型或前端自报的owner作为授权。继续使用CSRF保护。

### 并发、删除与返回前复核

偏好变更在短事务中锁定用户级revision行；MySQL使用不重置revision的条件upsert，H2使用仅不存在时插入的MERGE。两个编辑提案基于同一事实版本时，只允许第一个成功，第二个返回409，不自动换近义词重试。

删除绑定事实ID与expectedVersion；事实变为DELETED并清空正文，取消相关未确认编辑提案，递增用户revision。审计仅保留操作、ID、版本和时间。再次新增相同文字使用新ID，已消费／取消提案不能复活原记录。过期待确认提案在列表和操作入口惰性清空正文；没有声称已经删除历史聊天或备份中的所有旧文字。

每轮主聊天重新读取当前SQL快照，空列表也显式替换本轮偏好提示。没有向量库双写、答案缓存或额外事实源，所以无需引入Qdrant outbox。历史用户原话和摘要可以仍有旧文字，但只是历史数据，不会被写回为当前偏好；不能保证模型永不提及历史中的同一个词。

ChatWorkflow在请求开始捕获偏好revision；最终回复、会话状态及摘要提交前，在同一SQL事务中锁定用户revision并复核。运行中有偏好变更则返回409，旧派生回复不保存，内存恢复为已提交状态。线性化点是最终SQL提交，不能撤回已发送响应或声明整个系统具有分布式会话一致性。

### 推荐与专家

RecommendationService每轮把当前偏好合并进本轮有效条件，执行现有Java检查；完整性未知仍是UNKNOWN。普通排除偏好可被本轮明确放宽，但已确认过敏条件仍保留。显式本轮质地倾向优先于长期倾向。

跨轮State保存不含长期偏好派生项的基础条件、使用过的偏好revision和不可作为事实恢复的有效条件指纹。这样删除偏好后不会从旧Requirements.avoid或preferences恢复已删除限制。候选资料可复用，检查和报价重新执行；偏好revision变化推进需求版本；本轮临时放宽普通偏好、下一轮恢复长期偏好时，也按有效条件指纹变化推进版本。用户自己明确设置的条件与确认过敏约束不因删除普通偏好而消失。

研究任务接收必要的排除与软倾向，独立报价任务只接收已经允许的候选及报价条件，不传肤质、成分排除或质地偏好。single对照模式保留其原有任务内历史语义，不宣称具备独立专家同等隔离。照片、餐食与独立成分接口不额外读取普通选品偏好；过敏校验沿用原画像。

## 验证与复现

新增覆盖包括：真实本地HTTP三轮工具协议清理、最终wire前缀稳定、孤立／重复工具协议拒绝、失败不推进状态、确认与编辑版本、过期／取消、身份与CSRF、跨用户ID、两线程编辑、生成中删除后的旧回复拒绝、同会话删后重筛、普通偏好不改过敏画像，以及新JVM的SQL偏好恢复。

固定HTTP协议数据没有真实模型理解能力，不能据此声称自然语言质量或生产成本改善。`evaluation/phase3-fixture.json`保留实际请求验证结果。

真实MySQL验证使用全新临时MySQL 8.4.8容器与独立测试库，验证DDL、确认、并发编辑、删除正文清空、revision校验与事务回滚；不触碰既有用户数据库。结果见evaluation/phase34-mysql.json与phase34-mysql-tests.json。浏览器使用Chromium实际走通新增、明确确认、编辑再确认、删除及刷新，结果见phase34-ui.json和preferences-confirmed.png。

默认测试最终225项：217通过、8跳过，0失败、0错误；打包通过。详见evaluation/phase34-default-tests.json和phase34-build.json。显式MySQL测试是默认跳过项之一，单独运行结果不要重复加到默认总数。

```bash
mvn test
mvn -Dtest=ContextOptimizationTest,ContextPrefixHttpTest,ExpertCompactionHttpTest,PreferenceIntegrationTest,PreferenceRestartProcessTest test
mvn -DskipTests package
```

真实MySQL测试只允许指向专用测试库，会创建表和测试记录。设置SKINCARE_PREFERENCE_MYSQL_TEST=true及SKINCARE_PREFERENCE_MYSQL_URL/USER/PASSWORD后运行：

```bash
mvn -Dtest=PreferenceMySqlLiveTest test
```

页面验证脚本：`python scripts/preference/verify-preferences-ui.py --url http://127.0.0.1:3000`。仅对专用localhost测试实例运行，会创建虚构账号。需要已安装Python Playwright与Chromium；截图和结果写target/context-evaluation。没有自动打开或发布用户预览。

## 配置与限制

旧15表H2迁移CLI没有扩展为新增偏好表的通用跨库迁移；若迁移已经含偏好数据的H2实例，须另行迁移并核对这些新表。

新增配置：SKINCARE_CONTEXT_COMPACT_ENABLED=true、SKINCARE_CONTEXT_RECENT_TOOL_GROUPS=1、SKINCARE_CONTEXT_COMPACT_TRIGGER=0.60、SKINCARE_PROMPT_CACHE_MODE=UNSUPPORTED。值在启动时校验。SKINCARE_CONTEXT_ENABLED=false会绕过上下文保护和摘要／清理，但普通偏好SQL生命周期独立保留；关闭清理单独设置COMPACT_ENABLED=false。

本轮没有显式Prompt Cache断点或真实供应商缓存收益实验，没有语义向量记忆、自由文本永久事实自动学习、统一熔断、分布式聊天锁或生产性能压测。SQL偏好对已有聊天的语义影响仍需真实模型评测；当前用确定性规则和实际请求捕获保证数据流与提交边界。
