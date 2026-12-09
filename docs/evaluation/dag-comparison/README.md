# DAG 评估材料

先看 [实测报告](report.md)、[30 个固定场景](scenarios.json)，再看 [人工语义审阅](manual-review.md)。所有用户及产品输入均为虚构测试资料。

- `scenario-results.json`：同一组 30 场景的改造前后自动断言。
- `performance-samples.csv`：正式 HTTP 压测逐请求数据；不包含预热。
- `performance-comparison.json`：同条件 P50/P95 汇总以报告为准，10% 门槛逐格判断。
- `initial-performance-comparison.json`、`first-regressions.json`：保留初轮失败，不覆盖为成功。
- `raw/`：逐轮实际回复、模型请求、会话快照和来源。未收录模型内部推理内容。
- `live-summary.json`、`live-turns.csv`、`retest-results.json`：真实模型观测；不能据此宣称稳定真实 P95。
- `node-log-examples.log`：真实日志示例，含已执行/跳过/超时/纠错节点。
- `junit-results.json`：本次默认测试结果，排除了旧日期的残留测试报告。

## 复现

需要 Linux、Python 3 标准库、Java 17+、Maven，以及旧提交的独立工作树：

```shell
git worktree add --detach /tmp/skincare-before-dag 17b9d4a
mvn test
python3 scripts/evaluate-dag.py --samples 300 --warmup 100 --output target/dag-comparison/reproduce
```

脚本会把测试用 `ComparisonServer.java` 复制到旧工作树的 test 目录，修改它的测试输出目录，不修改旧版本业务源码。评估端点仅在测试 classpath、`dag-comparison` profile 下存在，不进入生产 jar。HTTP 请求仍通过注册、认证和 CSRF 校验。压测不含注册耗时。

只有显式加 `--live` 才调用真实模型。需事先配置 `SKINCARE_LLM_API_KEY`；可指定 `SKINCARE_LLM_BASE_URL`、`SKINCARE_LLM_MODEL`。默认 DeepSeek/deepseek-flash，单次真实调用有预算限制。不需要为模拟测试配置外部密钥。

```shell
python3 scripts/evaluate-dag.py --only-live --live --candidate-only --scenario-ids M07,I29 --max-live-calls 16 --output target/dag-comparison/live-reproduce
```

真实模型测试仍使用固定检索资料和模拟搜索；实际 Tavily、真实网页解析、完整书籍向量检索的外部服务链路尚未在此实验验证。费用单价未配置，报告只统计供应商实际返回的 token，不估算金额。

## 本次修改位置

- `workflow/DagExecutor.java`：节点状态、跳过原因、聚合轨迹、取消任务清理。
- `workflow/CallMetrics.java`、`RequestModelMetrics.java`、`DagDiagnostics.java`：实际调用与用量计数、请求隔离、图版本及分支。
- `chat/ChatWorkflow.java`、`IngredientWorkflow.java`：执行统计、请求标识、排查回复优先关联、降级记录。
- `chat/ChatService.java`、`ingredient/IngredientService.java`：模型客户端复用、JSON 输出、实际模型计数、工具循环上限、已确认过敏匹配。
- `chat/ModelChatTurn.java`、`SkinConsultation.java`：无效追问与虚假成功声明检查、暂停保留状态、解释问题识别。
- `ingredient/IngredientEvidenceService.java`：补充信息时一次只问一个问题。
- `profile/ProfileTools.java`：读取工具实际执行计数。
- `chat/ChatController.java`：响应头中的 workflow、用量、次数、降级标志。
- `src/test/java/.../chat/ChatWorkflowDagTest.java`、`ModelFollowupIntegrationTest.java`、`SkinConsultationTest.java`、`ingredient/IngredientServiceTest.java`、`workflow/RequestModelMetricsTest.java`：路径、次数、回归和隔离断言。
- `src/test/java/.../evaluation/ComparisonServer.java`、`scripts/evaluate-dag.py`：同条件 HTTP 回放与压测。
- `scripts/report-dag-evaluation.py`：从真实产物汇总报告。

包路径以上均以 `src/main/java/com/skincarecopilot/` 为根，测试以 `com/skincarecopilot/` 为包根。
