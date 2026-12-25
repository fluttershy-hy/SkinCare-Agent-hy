package com.skincarecopilot.context;

/** A local refusal: never send an oversized request or silently discard protected facts. */
public class ContextLimitException extends RuntimeException {
    public ContextLimitException(){super("当前资料超出上下文预算，或任务已取消。请缩小本轮资料；历史过长时请开启新会话。");}
}
