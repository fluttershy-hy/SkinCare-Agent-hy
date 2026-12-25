# Configuration and verification

> 后续阶段三、四已实施，当前能力与验证见 [phase34.md](phase34.md)。本文件中的未实现项描述阶段一、二结束时的范围。

Build and test in this checkout using Java 17+ and Maven. Cloud currently uses `/workspace/.tools/bin/mvn` (JDK 21, Java 17 target). Do not run concurrent Maven writers in this checkout.

```bash
mvn test
mvn -Dtest=ContextGuardTest,ContextToolLoopTest,ConversationContextIntegrationTest,ContextRestartProcessTest test
mvn -DskipTests package
```

The focused suite uses isolated H2 and local fake OpenAI-compatible HTTP servers. It exercises actual serialized tool rounds and authenticated MVC chat requests, plus subprocess disk recovery. No real user data, books or paid model requests are needed. Fake usage is protocol fixture data, never evidence of real provider cost. Actual MySQL/Qdrant integration remains under the existing explicit test switches and is separately reported.

## Defaults

| Environment variable | Default | Meaning |
|---|---:|---|
| SKINCARE_CONTEXT_ENABLED | true | Enable budget/L0 and main-chat summary policy |
| SKINCARE_CONTEXT_WINDOW | 32768 | Configured model window; verify against provider |
| SKINCARE_CONTEXT_OUTPUT | 2048 | Reserved/capped model output |
| SKINCARE_CONTEXT_MARGIN | 1024 | Framing/tokenizer uncertainty reserve |
| SKINCARE_CONTEXT_TOOL | 8192 | Estimate allowance for one tool result |
| SKINCARE_CONTEXT_ALL_TOOLS | 16384 | Aggregate tool-result allowance per request |
| SKINCARE_CONTEXT_RECENT_TURNS | 8 | Recent complete visible turns after summary |
| SKINCARE_CONTEXT_BATCH_TURNS | 16 | Maximum older turns per preparation batch |
| SKINCARE_CONTEXT_SUMMARY | 8192 | Maximum serialized extractive summary estimate |
| SKINCARE_CONTEXT_SUMMARY_OUTPUT | 1024 | Model summary draft output cap |
| SKINCARE_CONTEXT_SUMMARY_TIMEOUT_SECONDS | 10 | Summary HTTP timeout, clamped 1..20 seconds |

All counts are conservative estimates unless explicitly described as bytes or provider usage. Trigger thresholds are not a claim that 85–92% is optimal. Summary triggers depend on recent/batch sizes and estimated history volume.

The additive CREATE TABLE for conversation_summary is included in MySQL, H2 and compatibility schema files. Existing Spring SQL initialization creates it without deleting rows. Back up production data and review DDL before applying outside development. There is no schema rewrite or profile migration.

## Disable / rollback

Bash:

```bash
SKINCARE_CONTEXT_ENABLED=false mvn spring-boot:run
```

PowerShell:

```powershell
$env:SKINCARE_CONTEXT_ENABLED='false'
mvn spring-boot:run
Remove-Item Env:SKINCARE_CONTEXT_ENABLED
```

Disabling bypasses new context guards and summaries and uses legacy recent-window memory. It does not delete the full chat history, confirmed profiles, or saved summary rows. Re-enabling with too much uncovered backlog can explicitly refuse the old session; start a new session or build a separately reviewed catch-up migration rather than silently dropping its history. No provider-cache parameter is sent.

## Demonstration

Run the focused tests with their dedicated small recent window (three turns). They seed long synthetic replies and original user changes, capture summary/main-model HTTP requests, verify old reply bodies are no longer injected after summary, update current profile/recommendation conditions, and verify a fresh JVM reloads persisted summary plus uncovered messages. Invalid/invented summaries, 503, timeout, excessive backlog, transaction failure and stale summary version retain committed state.

For ordinary manual use: configure existing MySQL/Qdrant and model credentials as before, start the app, continue a conversation beyond the configured recent window. Logs expose `context countMethod=...` and `context summary status=...`; existing workflow logs expose degraded status and total model usage, including summary calls. A summary may increase calls and latency. Do not interpret shorter input as lower cost without measuring the additional summary call.

### 摘要模型思考模式

`SKINCARE_CONTEXT_SUMMARY_THINKING` 只影响后台摘要客户端：

- `AUTO`（默认）：仅当服务主机为 `api.deepseek.com` 且模型名为 `deepseek-flash` 时，发送 HTTP 顶层 `thinking: {type: disabled}`。
- `DISABLED`：显式给摘要请求发送关闭参数，适用于已经核实兼容的转发器；不要给不支持该参数的服务使用。
- `PROVIDER_DEFAULT`：不发送此覆盖参数，沿用供应商默认行为。

主回答客户端不受该配置影响。摘要输出默认上限仍为1,024，近期原文默认8轮，触发与批次规则本轮未改变。关闭思考不替代JSON、轮次、角色、摘录来源、条数和长度校验。

Java实测复现使用 `CACHE_EVAL_DIR` 指定独立结果目录、`CACHE_EVAL_STRATEGIES=C` 只执行完整治理组，运行 `PromptCacheBenefitLiveTest`。经过本地测量转发器时必须显式设置 `SKINCARE_CONTEXT_SUMMARY_THINKING=DISABLED`，因为AUTO不会把回环地址自动识别为官方DeepSeek服务。不要覆盖原第一轮目录或混合新旧逐次调用记录。

### 九项定义与末尾摘要指令

九项名称不变，具体定义、应填内容与反例集中在 `src/main/resources/prompts/history-summary-v2.txt`。
候选对象只能是实际待比较的商品或明确备选方案，不能将代号、普通知识问题、肤质或预算塞入该栏；无适用内容就返回空数组。

`SKINCARE_CONTEXT_SUMMARY_PREFIX_REUSE=true`（默认）会尝试复用最近一次已提交主模型请求的原系统规则、工具定义和消息顺序。
末尾追加来源卡片及USER角色的摘要指令，保留主系统的answer/nextQuestion外层协议；后台解包后仍做九项和原文引用检查。
摘要API请求设置 `tool_choice=none`，直接调用模型而不挂工具执行器；供应商若仍返回工具请求则拒绝。

快照仅用于优化，按用户/会话隔离，SQL事务成功后才保存，使用前复核SQL轮次、偏好revision和画像。
最多64份，每份估算体积不超过64KiB，15分钟后不再使用，访问时清理过期项；进程重启无需恢复快照，仍可用SQL历史整理。
没有快照、边界不一致或原前缀加尾指令超预算时，不改写原前缀，回退来源独立请求。

若供应商明确返回连续两次缓存读取为0，暂时停止该会话前缀复用15分钟，避免反复携带较长上下文；字段缺失是未知，不当0计。
这不是摘要生成失败冷却，当前摘要失败后仍可能在下一轮重试。

正式链路测试中四次摘要保留前缀且通过校验，但读取缓存均为0。参数、思考模式、消息角色和供应商实现都可能影响缓存；尚未确认具体原因，不保证仅靠把Prompt移到末尾就命中。
同关思考的小型对照曾读到512 Token，不能据此宣称正式主会话已共享缓存。可设置该开关为false，仅保留短输入九项摘要以避免未验证的前缀成本。

结果、未命中的SYSTEM尾实验和实际报文均保存在 `evaluation/summary-tail-prefix/`，没有混入原第一轮结果。
