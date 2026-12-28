# 单轮 DAG 编排

当前 `/api/chat` 由 `ChatWorkflow.defineGraph()` 驱动。直接粘贴成分表的 `/api/ingredients/analyze` 由 `IngredientWorkflow` 驱动，复用同一组 `IngredientService` 节点。跨轮事实继续保存在 `SkinConsultation.Step` 和原 `consultation_state` 表中。

## 实际图定义

- `ChatWorkflow.defineGraph()` 定义入口、业务分流、产品获取及核验、失败补充、汇合和保存。
- `ChatService.defineChatNodes()` 定义事实更新、意图路由、可选检索、Prompt、生成、校验、一次纠错、再次校验和完成。
- `IngredientService.defineNodes()` 定义解析与画像读取、确定性成分匹配、证据检索、生成、校验、一次纠错、再次校验和完成。
- [完整导出图](chat-dag.mmd) 由 `ChatWorkflowDagTest.exportsActualGraphDefinition` 从真实边定义生成。实线表示成功边，虚线表示失败边；每条成功边的具体谓词在上述 Java 图定义中。

下面保留主要条件，方便阅读完整图。

```mermaid
flowchart TD
    V[request.validate] --> R[session.restore]
    R --> B[business.route]
    B -->|普通对话| F[chat.facts]
    F --> C[chat.route]
    C -->|需要知识依据| K[chat.retrieve]
    C -->|当前路由无需检索| P[chat.prompt]
    K --> P
    P --> G[chat.generate]
    G --> Q[chat.validate]
    Q -->|合法| CF[chat.finish]
    Q -->|输出不合法| X[chat.correct]
    X --> Q2[chat.revalidate]
    Q2 --> CF
    B -->|产品| L[product.load]
    L -->|本地没有资料且目录未命中| S[product.search]
    L -->|有候选页面| W[product.verify0 到 verify4]
    S -->|有候选页面| W
    S -->|失败或没有结果| U[product.supplement]
    W -->|全成分候选| I[ingredient.prepare]
    L -->|已保存成分表| I
    I --> M[ingredient.match]
    M --> E[ingredient.retrieve]
    E -->|可生成| IG[ingredient.generate]
    IG --> IV[ingredient.validate]
    IV -->|无效| IC[ingredient.correct]
    IC --> IR[ingredient.revalidate]
    IV -->|有效| IF[ingredient.finish]
    IR --> IF
    E -->|过敏命中或模型未配置| IF
    W -->|仅有分析表| T[product.matchTable]
    W -->|没有取得成分表| U
    B -->|餐食| ME[meal.plan]
    CF --> J[response.join]
    IF --> J
    T --> J
    U --> J
    ME --> J
    J --> SAVE[response.save]
```

完整图还包含未提及具体产品时直接请求补充，以及检索或生成节点运行失败后的 `response.fallback`。解析失败与节点运行失败分别处理。两次输出校验仍不通过时，`chat.finish` 仅显示可用正文；网络或运行异常走失败边；纠错调用失败时也保留首轮可用正文。成分生成异常仍经过原有业务降级，以保留过敏命中等规则结果。

## 执行器行为

`DagNode<C>` 是节点接口，`DagGraph<C>` 保存节点、条件边和拓扑顺序，`ChatWorkflow.Execution` 是本次请求共享数据。它只引用本轮结果及原有咨询状态，持久化事实由原有服务维护。

图构建时检查重复节点、重复边、未知端点、入口前驱、不可达节点及环。执行器按拓扑顺序逐个执行节点。前驱成功且边条件成立才激活后继；失败边在前驱失败或超时时激活。未激活节点记录 `SKIPPED`，其成功边不会激活后继。汇合节点等待所有前驱处理结束，并在任一有效入边被选择时执行一次。

每个执行都有独立 `runId`。HTTP 响应头 `X-Workflow-Id` 可关联日志。节点记录 `RUNNING`、`SUCCEEDED`、`SKIPPED`、`FAILED`、`TIMED_OUT` 及耗时。校验节点正常执行但输出不合格时，其节点状态仍为 `SUCCEEDED`，校验结果为 `valid=false`，随后条件边选择纠错。

默认节点预算 60 秒，单页产品核验预算 20 秒。定时器中断当前执行线程，业务节点保持顺序执行；HTTP 客户端同时使用自身超时，聊天和成分模型单次 HTTP 超时 25 秒、HTTP 自动重试为 0。画像工具每次生成的模型工具循环上限为 2，以容纳一次画像工具调用及最终回复；模型 HTTP 调用和工具实际执行次数分别计数。任意忽略中断的自定义节点需要自行配合取消或设置客户端超时，执行器会等待其返回，避免业务节点在后台晚写状态。

聊天纠错使用 `generate → validate → correct → revalidate → finish`，每个节点最多执行一次。第一版节点顺序运行。查询候选最多核验五个页面，各自使用独立前向节点。

## 状态与最终保存

`ConversationLocks` 让文字聊天和直接成分分析共用会话锁。聊天图恢复原状态后执行业务。只有 `response.save` 提交实际回复和 `ChatService.SessionState`，事务由 `ConversationStore.saveChat/saveTurn` 完成。失败分支先产生最终降级响应，再进入同一保存节点。数据库写入异常会回滚回复和状态，保存节点不会自动重试。

这里保证单次执行的最终提交只有一次。调用方再次提交相同 HTTP 请求时，仍会被视为新的请求。

## 复现与结果

默认测试套件与追加回归的报告共 111 项，110 项通过、1 项可选测试跳过。执行下列命令可重新生成完整图、六条路径的逐节点结果，以及执行器验证结果。

```shell
mvn -Dtest=ChatWorkflowDagTest,DagExecutorTest test
```

输出位于 `target/dag-evaluation/actual-graph.mmd` 和该目录各场景 TSV。[已记录的执行示例](dag-execution-examples.tsv) 来自本地模拟 OpenAI 兼容接口，耗时用于核对实际执行路径。

| 场景 | 核对结果 |
| --- | --- |
| 烟酰胺知识问答 | 执行检索、生成、校验和一次最终提交 |
| 什么叫多轮对话 | 跳过检索，执行生成与校验 |
| 本地缺少产品成分 | 执行搜索、候选核验、成分匹配和分析 |
| 产品搜索抛出 IOException | 记录 FAILED，请求补充产品资料，保存一次 |
| 连续两次输出无效 JSON | 只执行一次 correct，之后正文降级 |
| 恢复多轮状态后回答脸颊 | 保留 area，并继续到 exerciseDuration |
| 节点超时 | 中断测试节点，选择前向降级边，汇合后提交一次 |
| 保存状态时数据库约束失败 | 回复与状态一同回滚 |

## 尚沿用原流程的部分

- 痤疮照片入口仍在 `AcnePhotoController/AcnePhotoService` 内编排视觉观察与建议。
- 餐食请求已是聊天图的一条业务分支，`MealPlanService` 内部的三次草稿与过敏校验循环仍由原服务执行。
- 登录、画像 CRUD、文章目录、原始知识检索、成分表确认保存等独立接口保持原服务调用。
- 首版业务分流复用 `ChatRouter` 与 `ProductQuestionDetector` 的现有规则，模型负责回答、语义理解及追问选择。

评估入口与真实结果见 [DAG 对照评估](../evaluation/dag-comparison/report.md)。INFO 日志按请求聚合全部节点轨迹（含跳过原因），逐节点日志使用 DEBUG；响应头提供调用次数、纠错次数和可获取的 token 用量。用量缺失时以 `X-Usage-Complete=false` 区分，不能当成零成本。
