package com.skincarecopilot.workflow;

import dev.langchain4j.model.chat.listener.*;
import java.util.concurrent.atomic.AtomicInteger;

/** 只记录供应商实际返回的用量。缺失用量与零 token 区分。 */
public final class CallMetrics implements ChatModelListener {
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicInteger responses = new AtomicInteger();
    private final AtomicInteger usageResponses = new AtomicInteger();
    private final AtomicInteger input = new AtomicInteger();
    private final AtomicInteger output = new AtomicInteger();
    private final AtomicInteger tools = new AtomicInteger();
    private final AtomicInteger corrections = new AtomicInteger();
    @Override public void onRequest(ChatModelRequestContext context) { calls.incrementAndGet(); }
    @Override public void onResponse(ChatModelResponseContext context) {
        responses.incrementAndGet();
        var usage = context.chatResponse().tokenUsage();
        if (usage != null && usage.inputTokenCount() != null && usage.outputTokenCount() != null) {
            input.addAndGet(usage.inputTokenCount());
            output.addAndGet(usage.outputTokenCount());
            usageResponses.incrementAndGet();
        }
    }
    public void toolCalled() { tools.incrementAndGet(); }
    public void corrected() { corrections.incrementAndGet(); }
    public Snapshot snapshot() {
        return new Snapshot(calls.get(), tools.get(), corrections.get(), input.get(), output.get(),
                calls.get() == responses.get() && responses.get() == usageResponses.get());
    }
    public record Snapshot(int modelCalls, int toolCalls, int corrections, int inputTokens,
                           int outputTokens, boolean usageComplete) { }
}
