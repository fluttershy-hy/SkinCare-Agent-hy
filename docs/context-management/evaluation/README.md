# Phase 1–2 actual verification

> 后续阶段三、四默认回归225项（217通过、8跳过），真实MySQL另行1项通过，Chromium页面流程通过；见../phase34.md及phase34-*.json。下文保留阶段一、二历史记录。

Base: c217581. Branch: feature/context-management. All commands were executed in the isolated worktree `/workspace/SkinCare-Agent-context`. No external paid model was called. No actual MySQL/Qdrant experiment was run for this change.

## Runs

| Run | Total | Passed | Skipped | Failures/errors |
|---|---:|---:|---:|---:|
| Fresh baseline `mvn -q test` | 187 | 180 | 7 | 0/0 |
| Final complete `mvn -q test` | 205 | 198 | 7 | 0/0 |

The 18 new tests belong to ContextGuardTest (5), ContextToolLoopTest (1), ConversationContextIntegrationTest (11), ContextRestartProcessTest (1). Targeted reruns overlap with these counts and are not added to the total. The original missing-key/controller tests are also included in the final complete run.

See default-tests.json for suite counts and the seven exact skipped methods: real model/search/storage experiments and unconfigured local reranker. Test usage responses are synthetic and do not measure actual model consumption. Historical implementation failures and repairs are recorded in failure-history.json; raw local logs are retained under `/workspace/context-phase12-evidence`.

## Observed fixture results

- Oversized-tool protocol fixture: full result 108,072 UTF-8 bytes; actual HTTP tool-result content after projection 877 bytes. Two provider-protocol requests were captured (before and after tool execution). Full Java data and its fragrance-match check remained intact; tool call ID and UNKNOWN were preserved.
- Summary fixture: the same historical text range used 6,613 UTF-8 bytes before summarization and 3,176 bytes for summary plus recent turns. All five covered user statements were retained verbatim. One additional summary call and one final chat call were captured.

These are fixed synthetic observations, not general compression ratios, actual token savings, latency improvements, factual accuracy, or cost reductions. The summary fixture's fake model returns empty classification categories; it proves ledger preservation, request plumbing and transactions, not natural-language summarization quality. Tests separately reject invented quotes and verify current profile/recommendation conditions remain explicit.

## Failure and recovery checks

- Invalid summary JSON, invented quote, external 503 and actual HTTP timeout do not advance coverage.
- Summary-table write failure after reply/state writes rolls all three back; memory reloads committed state.
- Stale summary version rolls back the attempted new reply.
- Repeated summary versions cover the original history once without duplicate source IDs.
- New service instances recover SQL state; independent Java subprocesses write/exit/read a file-backed H2 database to verify actual fresh-JVM recovery.
- Authenticated MVC chat invokes the mechanism; another user's ID is forbidden before model access.
- Oversized protected input never reaches the provider. Multiple result outputs share an aggregate cap. Unicode prefixes do not split supplementary characters.
- Excessive unprocessed backlog explicitly degrades without deleting history or sending an oversized model request.

## Build and limits

`mvn -q -DskipTests package` and `git diff --check` are recorded separately in build.json after completion. Existing user databases and Docker services were not modified. Additive MySQL DDL is provided but actual MySQL application/startup must be verified in its configured environment before deployment.

To evaluate real quality later, supply fixed long-conversation tasks and a bounded paid-model run, and report retained conditions, answer quality, extra summary input/output, endpoint latency and actual usage. This phase intentionally does not claim a complete A/B/L0–L3 benchmark, cache hit rate or lower end-to-end cost.
