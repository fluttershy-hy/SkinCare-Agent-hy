# Phase 1–2 baseline and scope

> 后续阶段三、四已实施，当前能力与验证见 [phase34.md](phase34.md)。本文件中的未实现项描述阶段一、二结束时的范围。

Base: `c2175819fad8c8e259f9f9ae04d4587748471a43`, inspected directly from GitHub main and a new isolated worktree. The pre-existing `/workspace/SkinCare-Agent-hy` worktree is left untouched. No repository AGENTS.md applies to this checkout.

Baseline `mvn -q test` executed in the new worktree: 187 tests, 0 failures, 0 errors, 7 skipped (see evaluation/baseline-tests.json). The handover's 186 is an older recorded run; it is not substituted for this actual execution.

## Existing call paths

- ChatService: AI Services + current confirmed profile tool. Every turn previously rebuilt at most ten visible question/answer turns. ConversationStore.find loaded all rows before that in-memory slice.
- ChatService.finish removes intermediate prompt/tool content from the reusable visible chat memory. The main chat therefore has no persistent cross-turn tool transcript to microcompact.
- IngredientService: independent AI Service generation and correction, no automatic chat history.
- AgentCollaboration: independent research/quote/supervisor services; single-agent comparison has request-local memory. ExpertHandoff already projects results; raw evidence references resolve only in the current Run.
- OpenAiMealDraftGenerator: independent structured meal generation; its service retains the existing maximum three attempts.
- AcnePhotoService: raw HTTP calls outside the chat DAG; first call includes image data, second call includes text observation and retrieved knowledge.
- ConversationStore.saveTurn: reply and business state short transaction. Existing JVM session lock is not distributed concurrency control.

## This implementation

Adds per-provider-request text estimation and final rejection, per-result/aggregate tool model-view limits, bounded recent/incremental SQL, and main-chat persistent summaries with transactional coverage advancement. Keeps raw data used by Java business validators. New additive table: conversation_summary.

No L1 provider cache claim, L2 breakpoint algorithm, vector user-memory store, chat preference write tool, global circuit breaker, or new distributed scheduler. No paid provider experiments were run for this change.
