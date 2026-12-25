# Phase 1–2 design

> 后续阶段三、四已实施，当前能力与验证见 [phase34.md](phase34.md)。本文件中的未实现项描述阶段一、二结束时的范围。

## Request boundary and budget

ContextPolicy is injected into ChatService, IngredientService, AgentCollaboration and OpenAiMealDraftGenerator. ContextGuard wraps the actual ChatModel, so automatic AI Services tool round trips and correction calls are checked as well as the first request. It preserves default parameters and supported capabilities; provider listeners remain on the delegate to avoid double-counting usage.

Input budget = configured model window − reserved output − margin. Counting method is explicitly `ESTIMATED_UTF8_BYTES_PLUS_FRAMING`: UTF-8 bytes of message representations and request parameters, plus framing allowances. This deliberately overestimates many texts. It is not the provider tokenizer, not an exact model-window proof, and not actual usage. Model/configuration must be set to a window supported by the actual provider. Final over-budget requests are rejected before network I/O, never trimmed by dropping protected profile or current input. Output tokens are explicitly capped. Existing call/time/correction limits still apply.

Photo requests have separate wire-size enforcement (8 MiB including Base64 JSON) and text request checks. Image tokens cannot be inferred from Base64 bytes; image-token admission is not claimed. Existing pixel/file limits remain. Text and vision currently share the configured output cap; validate provider support before changing models.

## L0 model views

The guard modifies a copy of ToolExecutionResultMessage at the provider boundary. Original Java product/ingredient/quote objects and AI Services' original tool data are not changed. Preserve tool call IDs, name, error flag and attributes. Tool calls are not removed or reordered.

Small results pass unchanged. Large JSON is structurally projected: prioritize IDs, status, source, specification, evidence references, missing information and simulation markers; bound depth, fields, items, text and final bytes. Every projected result has `truncated=true` and a PARTIAL warning; if even that projection is too large, return a small OUTPUT_TOO_LARGE envelope. Non-JSON text uses a Unicode-safe excerpt inside JSON. Neither partial data nor an omitted field proves completeness or absence. Confirmed-profile output is protected and never truncated; if protected outputs violate total budget, reject the call.

Aggregate tool results share an allowance; excessive call/result counts can cause a local refusal. No automatic retries are added. Existing run-local evidence tools remain authorized and their outputs are bounded again. No fake persistent evidence ID is created. This phase does not archive every large output in a new store; cross-restart product evidence remains out of scope. The model may narrow an existing authorized query or use current Run evidence tools, not assume arbitrary omitted material can be retrieved.

## Main-chat summaries

ConversationContextService reads the active SQL summary and a bounded batch of uncovered turns. It never loads the entire history for model recovery. Default recent window: eight visible turns. A count trigger normally fires after more than eleven uncovered turns; a size trigger can fire earlier. One bounded model summary attempt is allowed per user request, no summary correction loop or recursion. Summary generation has a separate capped output and 10-second default HTTP timeout, within the outer chat.prompt node timeout.

This is a conservative **extractive** summary rather than unconstrained paraphrase:

1. Carry forward an ordered ledger containing every covered user statement verbatim with its original turn ID. Never let the model rewrite negations, scope or condition changes.
2. Ask the model, with no tools registered, for nine categories: goals, constraints, candidates, corrections, conclusions, changes, unknowns, position, nextActions.
3. Category entries must be exact contiguous quotes from an available source turn with role USER or ASSISTANT. Check schema, count, lengths, ownership-scoped source membership and exact substring. Older category quotes are bounded; the covered user ledger remains intact.
4. Historical user statements are USER_REPORTED; assistant quotes are MODEL_OUTPUT. They are not confirmed diagnoses, current profile facts or product evidence. Quotes from historical assistant replies do not become verified evidence merely because their text exists.
5. Current profile is fetched separately every request, and the existing current consultation/recommendation state is appended as authoritative task data. It overrides historical conditions; summary never writes the profile.

The ledger deliberately trades unlimited compression for faithful preservation. When it no longer fits summary budget, do not truncate it to manufacture success. Keep the last committed summary and all uncovered messages, subject to the final request cap. If the full protected view cannot fit, stop with an explicit message rather than send an oversized request. A large pre-existing backlog beyond one bounded batch is also refused; this phase has no unlimited migration/catch-up job. New conversations summarized incrementally do not discard old user statements, but are not infinitely extensible. Stage 4 could add carefully verified semantic selection if required.

## Model memory timing

The main request uses a request-scoped MessageWindowChatMemory sized to hold the selected history plus tool/correction allowance. It does not let the legacy 20-message window delete unsummarized turns before admission. Exactly one selected history is seeded; the summary is injected once into the current prompt. Corrections reset that same request memory. The old registry remains for compatibility and explicit disabled-mode operation; its database recovery now uses SQL LIMIT.

## Commit, failure and restart

Preparing a summary produces only a Candidate(expectedVersion, expectedCoveredThrough, value). No SQL or reusable summary cache advances during model generation. Only a successfully validated final main-chat response can provide its candidate to response.save.

ConversationStore.saveChatWithSummary runs reply insert, consultation state write and summary compare-and-set in one short database transaction. First summary uses a unique (user,session) insert; later updates require the expected version and covered boundary. A conflict or any write failure rolls the entire transaction back. ChatWorkflow invalidates/restores in-memory state from committed SQL when execution throws. External model generation is outside the transaction.

On restart, load active summary and uncovered turns by stable numeric IDs, not array positions. Complete visible history remains in conversation_turn unchanged. Coverage and summary version are persisted; no volatile run-local evidence is represented as restart-safe. A new-JVM file-database test verifies disk recovery. JVM session locks remain single-instance; this is not a claim of full cross-instance chat consistency.

Invalid JSON, invented quote, provider failure, summary timeout or size violation: retain old summary and uncovered history; if that view fits, continue with a marked context degradation. Missing model key still returns the original 503 semantics. Local context rejection is a business degradation and does not change the missing-key contract. Logs report only sizes/status/version/error types, not historical source text or credentials.

## Deferred work

No explicit prompt-cache breakpoints, cache-read/write usage parsing, cache-aware L2 state machine, semantic persistent preferences, deletion/tombstone protocol, outbox vector synchronization, or circuit breaker has been added. Changing/deleting profiles while an answer is already executing retains the old project's concurrency limitations; this phase does not claim linearizable revocation.
