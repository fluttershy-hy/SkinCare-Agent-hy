package com.skincarecopilot.workflow;

import dev.langchain4j.model.chat.listener.*;
import java.util.function.Supplier;

/** 同步模型客户端可共享，调用统计在当前请求线程中绑定，结束后立即清理。 */
public final class RequestModelMetrics implements ChatModelListener {
    public static final RequestModelMetrics LISTENER = new RequestModelMetrics();
    private static final ThreadLocal<CallMetrics> CURRENT = new ThreadLocal<>();
    private RequestModelMetrics() { }
    public static <T> T within(CallMetrics metrics, Supplier<T> call) {
        CallMetrics previous = CURRENT.get();
        CURRENT.set(metrics);
        try { return call.get(); }
        finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }
    @Override public void onRequest(ChatModelRequestContext context) {
        if (CURRENT.get() != null) CURRENT.get().onRequest(context);
    }
    @Override public void onResponse(ChatModelResponseContext context) {
        if (CURRENT.get() != null) CURRENT.get().onResponse(context);
    }
}
